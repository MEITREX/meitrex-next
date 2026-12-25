"""Splits a recording into segments with one picture each, and its sound into pieces for transcription.

ffmpeg is a child of this process and inherits its confinement. It writes raw samples and frames into pipes, so this
process never parses anything from the file itself.
"""

import base64
import json
import math
import subprocess
from collections.abc import Callable, Generator, Iterator, Mapping, Sequence
from concurrent.futures import FIRST_EXCEPTION, Future, ThreadPoolExecutor, wait
from contextlib import contextmanager
from dataclasses import dataclass
from fractions import Fraction
from pathlib import Path
from typing import IO, Any

import cv2
import numpy as np
from numpy.typing import NDArray
from PIL import Image

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.models import AudioChunk, AudioSpec, FrameSpec, MediaMeta, MediaRequest, Segment
from meitrex_docproc.pictures import encode_features, encode_jpeg, wants_image, widest
from meitrex_docproc.workers.output import Output
from meitrex_docproc.workers.scenes import Frame, Scenes, Span
from meitrex_docproc.workers.sound import SAMPLE_RATE, find_cut, is_silent

_MAX_FRAME_HEIGHT = 4096


@dataclass(frozen=True)
class _File:
    path: str
    ffmpeg: str
    ffprobe: str
    demuxer: str

    def input(self) -> list[str]:
        """The demuxer is given, so a playlist or script cannot pass as a video, and only local files are opened."""
        return ["-protocol_whitelist", "file", "-f", self.demuxer, "-i", self.path]

    def ffmpeg_command(self, *arguments: str, before_input: Sequence[str] = ()) -> list[str]:
        start = [self.ffmpeg, "-hide_banner", "-nostdin", "-loglevel", "error", "-threads", "2", "-filter_threads", "2"]
        return [*start, *before_input, *self.input(), *arguments]


@dataclass(frozen=True)
class _Video:
    index: int
    width: int
    height: int


@dataclass(frozen=True)
class _Info:
    duration: float
    video: _Video | None
    audio_index: int | None


def detect_demuxer(head: bytes) -> str | None:
    """The ffmpeg demuxer for the first bytes of a file, or None for anything that is not taken."""
    if head[4:8] in (b"ftyp", b"moov", b"mdat", b"free", b"skip", b"wide"):
        return "mov"
    if head[:4] == b"RIFF":
        return {b"AVI ": "avi", b"WAVE": "wav"}.get(head[8:12])
    if head[:4] == b"FORM" and head[8:12] in (b"AIFF", b"AIFC"):
        return "aiff"
    for magic, name in (
        (b"\x1a\x45\xdf\xa3", "matroska"),
        (b"OggS", "ogg"),
        (b"fLaC", "flac"),
        (b"ID3", "mp3"),
        (b"FLV\x01", "flv"),
        (b"\x30\x26\xb2\x75\x8e\x66\xcf\x11", "asf"),
        (b"\x00\x00\x01\xba", "mpeg"),
    ):
        if head.startswith(magic):
            return name
    for first, packet in ((0, 188), (4, 192)):
        if len(head) > first + 2 * packet and all(head[first + n * packet] == 0x47 for n in range(3)):
            return "mpegts"
    if len(head) > 1 and head[0] == 0xFF and head[1] & 0xE0 == 0xE0:
        # The layer bits are zero in AAC and never in MP3.
        return "mp3" if head[1] & 0x06 else "aac"
    return None


def run(parameters: Mapping[str, Any], output: Output) -> list[str]:
    request = MediaRequest.model_validate({"source": {"url": ""}, **parameters["request"]})
    with Path(parameters["source"]).open("rb") as source:
        demuxer = detect_demuxer(source.read(1024))
    if demuxer is None:
        raise DocprocError(ErrorCode.UNSUPPORTED_TYPE, "The file is neither a known video nor a known audio format.")
    file = _File(parameters["source"], parameters["ffmpeg"], parameters["ffprobe"], demuxer)
    info = _probe(file)
    if info.duration > request.limits.max_seconds:
        raise DocprocError(ErrorCode.TOO_LARGE, f"The recording is longer than {request.limits.max_seconds:.0f} s.")
    output.send(
        MediaMeta(
            kind="VIDEO" if info.video else "AUDIO",
            duration_seconds=info.duration,
            has_video=info.video is not None,
            has_audio=info.audio_index is not None,
        )
    )

    # One thread per core would cost memory on a large machine; the pictures compared here are tiny.
    cv2.setNumThreads(1)
    # Both read the whole file and wait for ffmpeg most of the time.
    threads = ThreadPoolExecutor(max_workers=2)
    parts: list[Future[list[str]]] = []
    if request.audio and info.audio_index is not None:
        parts.append(threads.submit(_split_audio, file, info, info.audio_index, request.audio, output))
    if request.frames:
        parts.append(threads.submit(_segments, file, info, request, request.frames, output))
    # If one fails, its error is reported at once and the service kills the other with this process.
    done, _ = wait(parts, return_when=FIRST_EXCEPTION)
    return [warning for part in parts if part in done for warning in part.result()]


# --- probing --------------------------------------------------------------------------------------------------------


def _probe(file: _File) -> _Info:
    corrupt = DocprocError(ErrorCode.CORRUPT, "The recording cannot be read.")
    entries = (
        "format=duration:stream=index,codec_type,width,height,sample_aspect_ratio,duration"
        ":stream_disposition=attached_pic:stream_side_data=rotation"
    )
    command = [
        file.ffprobe,
        "-v",
        "error",
        *file.input()[:-2],
        "-show_entries",
        entries,
        "-of",
        "json",
        file.path,
    ]
    ran = subprocess.run(command, capture_output=True, check=False)
    try:
        found = json.loads(ran.stdout)
    except ValueError:
        raise corrupt from None
    streams: list[dict[str, Any]] = found.get("streams", [])
    # A cover picture of an audio file is a video stream too, but not a video.
    videos = [
        stream for stream in streams
        if stream.get("codec_type") == "video" and not stream.get("disposition", {}).get("attached_pic")
        and stream.get("width") and stream.get("height")
    ]  # fmt: skip
    audios = [stream for stream in streams if stream.get("codec_type") == "audio"]
    if not videos and not audios:
        raise corrupt
    duration = _seconds(found.get("format", {}).get("duration")) or _measure(file)
    if duration <= 0:
        raise corrupt
    return _Info(round(duration, 3), _video(videos[0]) if videos else None, audios[0]["index"] if audios else None)


def _seconds(value: object) -> float:
    try:
        seconds = float(str(value))
    except ValueError:
        return 0.0
    return seconds if math.isfinite(seconds) else 0.0


def _measure(file: _File) -> float:
    """The duration of a file that does not state it, such as a recording made by a browser."""
    command = file.ffmpeg_command("-map", "0", "-c", "copy", "-progress", "pipe:1", "-f", "null", "-")
    ran = subprocess.run(command, capture_output=True, check=False)
    times = [line.partition(b"=")[2] for line in ran.stdout.splitlines() if line.startswith(b"out_time_us=")]
    return _seconds(times[-1].decode("ascii", "replace")) / 1e6 if times else 0.0


def _video(stream: dict[str, Any]) -> _Video:
    width, height = int(stream["width"]), int(stream["height"])
    try:
        ratio = float(Fraction(str(stream.get("sample_aspect_ratio", "1:1")).replace(":", "/")))
    except (ValueError, ZeroDivisionError):
        ratio = 1.0
    if 0.1 < ratio < 10:
        width = max(1, round(width * ratio))
    rotations = [_seconds(data.get("rotation")) for data in stream.get("side_data_list", [])]
    if any(round(rotation) % 180 == 90 for rotation in rotations):
        width, height = height, width
    return _Video(int(stream["index"]), width, height)


# --- segments -------------------------------------------------------------------------------------------------------


def _segments(file: _File, info: _Info, request: MediaRequest, frames: FrameSpec, output: Output) -> list[str]:
    index = 0

    def send(span: Span) -> None:
        nonlocal index
        picture = Image.fromarray(span.frame) if span.frame is not None else None
        output.send(
            Segment(
                index=index,
                start_seconds=round(span.start, 3),
                end_seconds=round(span.end, 3),
                thumbnail=encode_jpeg(picture, request.thumbnail) if picture and request.thumbnail else None,
                image=encode_jpeg(picture, request.image)
                if picture and request.image and wants_image(request.image, letters=0)
                else None,
                features=encode_features(picture) if picture and request.features else None,
            )
        )
        index += 1

    if info.video is None:
        _equal_parts(info.duration, frames.max_segment_seconds, send)
        return []

    scenes = Scenes(frames.min_segment_seconds, frames.max_segment_seconds, info.duration, send)
    last: Frame | None = None
    count = 0
    width = widest(request.thumbnail, request.image, request.features) or 320
    for frame in _frames(file, info.video, min(width, info.video.width), frames.sample_seconds, info.duration):
        scenes.add(count * frames.sample_seconds, frame)
        last = frame
        count += 1
    if last is None:
        _equal_parts(info.duration, frames.max_segment_seconds, send)
        return ["VIDEO_UNREADABLE"]
    # The pictures may end before the sound does; the last one stays on screen.
    while count * frames.sample_seconds < info.duration:
        scenes.add(count * frames.sample_seconds, last)
        count += 1
    scenes.finish()
    return []


def _equal_parts(duration: float, longest: float, send: Callable[[Span], None]) -> None:
    parts = max(1, math.ceil(duration / longest))
    for part in range(parts):
        end = duration if part == parts - 1 else duration * (part + 1) / parts
        send(Span(duration * part / parts, end, None))


def _frames(file: _File, video: _Video, width: int, sample_seconds: float, duration: float) -> Iterator[Frame]:
    """One frame per sample interval, the n-th as shown at n * sampleSeconds."""
    height = min(_MAX_FRAME_HEIGHT, max(1, round(video.height * width / video.width)))
    # round=up: a frame goes to the next sampling point, so the picture is the one visible there.
    filters = f"fps=fps=1/{sample_seconds}:start_time=0:round=up,scale={width}:{height}:flags=area,setsar=1"
    command = file.ffmpeg_command(
        "-map", f"0:{video.index}", "-t", str(duration), "-an", "-sn", "-dn", "-vf", filters,
        "-pix_fmt", "rgb24", "-f", "rawvideo", "pipe:1",
        before_input=["-max_pixels", "50000000", "-skip_frame", "noref"],
    )  # fmt: skip
    size = width * height * 3
    with _reading(command) as pipe:
        while len(data := pipe.read(size)) == size:
            yield np.frombuffer(data, dtype=np.uint8).reshape(height, width, 3)


# --- sound ----------------------------------------------------------------------------------------------------------


def _split_audio(file: _File, info: _Info, stream: int, spec: AudioSpec, output: Output) -> list[str]:
    command = file.ffmpeg_command(
        "-map", f"0:{stream}", "-t", str(info.duration), "-vn", "-sn", "-dn", "-ac", "1",
        # Gaps are filled with silence, so that a sample number is a time.
        "-af", f"aresample={SAMPLE_RATE}:async=1:first_pts=0", "-f", "s16le", "pipe:1",
    )  # fmt: skip
    longest = int(spec.max_chunk_seconds * SAMPLE_RATE)
    waiting: NDArray[np.int16] = np.empty(0, dtype=np.int16)
    start = index = 0
    with _reading(command) as pipe:
        ended = False
        while not ended or len(waiting):
            if not ended:
                # One sample more than fits tells whether this is the last piece.
                wanted = longest + 1 - len(waiting)
                data = pipe.read(2 * wanted)
                ended = len(data) < 2 * wanted
                waiting = np.concatenate([waiting, np.frombuffer(data[: len(data) & ~1], dtype="<i2")])
            if len(waiting) == 0:
                break
            cut = len(waiting) if len(waiting) <= longest else find_cut(waiting[:longest])
            piece, waiting = waiting[:cut], waiting[cut:]
            silent = is_silent(piece, spec.silence_db)
            output.send(
                AudioChunk(
                    index=index,
                    start_seconds=round(start / SAMPLE_RATE, 3),
                    end_seconds=round((start + cut) / SAMPLE_RATE, 3),
                    silent=silent,
                    content_type=None if silent else "audio/ogg",
                    data=None if silent else base64.b64encode(_encode_opus(file.ffmpeg, piece)).decode("ascii"),
                )
            )
            start += cut
            index += 1
    return [] if index else ["AUDIO_UNREADABLE"]


def _encode_opus(ffmpeg: str, samples: NDArray[np.int16]) -> bytes:
    command = [
        ffmpeg, "-hide_banner", "-loglevel", "error", "-f", "s16le", "-ar", str(SAMPLE_RATE), "-ac", "1",
        "-i", "pipe:0", "-c:a", "libopus", "-b:a", "24k", "-application", "voip", "-f", "ogg", "pipe:1",
    ]  # fmt: skip
    return subprocess.run(command, input=samples.astype("<i2").tobytes(), capture_output=True, check=True).stdout


# --- pipes ----------------------------------------------------------------------------------------------------------


@contextmanager
def _reading(command: list[str]) -> Generator[IO[bytes]]:
    """The output of a program. Decoding errors end it early or are skipped by ffmpeg; what came out counts."""
    process = subprocess.Popen(command, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE)
    assert process.stdout is not None  # noqa: S101
    try:
        yield process.stdout
    finally:
        # It ends when nobody reads any more. No signals here: the confinement refuses them.
        process.stdout.close()
        process.wait()
