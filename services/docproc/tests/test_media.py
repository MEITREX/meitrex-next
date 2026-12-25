"""``/v1/media``."""

import base64
import itertools
from pathlib import Path
from typing import Any

import numpy as np
import pytest

from conftest import Service, Storage
from files import ffmpeg, picture, recorded, slide, sound
from meitrex_docproc.workers.media import detect_demuxer
from meitrex_docproc.workers.scenes import Scenes, Span
from meitrex_docproc.workers.sound import SAMPLE_RATE, find_cut, is_silent

_names = itertools.count()

FRAMES = {"sampleSeconds": 2, "minSegmentSeconds": 15, "maxSegmentSeconds": 300}
AUDIO = {"maxChunkSeconds": 600, "silenceDb": -40}


# --- without ffmpeg -------------------------------------------------------------------------------------------------


def spans(shown: list[int], shortest: float = 15, longest: float = 300, duration: float | None = None) -> list[Span]:
    """The spans of a recording that shows the slides ``shown``, one sample every 2 s."""
    slides = {n: np.asarray(slide(n, (320, 180))) for n in set(shown)}
    found: list[Span] = []
    scenes = Scenes(shortest, longest, duration or 2.0 * len(shown), found.append)
    for index, number in enumerate(shown):
        scenes.add(2.0 * index, slides[number])
    scenes.finish()
    assert found[0].start == 0
    assert found[-1].end == (duration or 2.0 * len(shown))
    assert all(before.end == after.start for before, after in itertools.pairwise(found))
    return found


def numbers(found: list[Span]) -> list[int]:
    known = [(n, np.asarray(slide(n, (320, 180)))) for n in range(8)]
    return [next(n for n, image in known if np.array_equal(image, span.frame)) for span in found]  # type: ignore[arg-type]


def test_a_new_slide_starts_a_segment() -> None:
    found = spans([1] * 20 + [2] * 15 + [3] * 30)
    assert [span.end for span in found] == [39, 69, 130]
    assert numbers(found) == [1, 2, 3]


def test_skipped_slides_do_not_represent_a_segment() -> None:
    found = spans([1] * 20 + [2, 3, 4] + [5] * 20)
    assert [span.end for span in found] == [39, 86]
    assert numbers(found) == [1, 5]


def test_long_segments_are_divided() -> None:
    found = spans([1] * 100, longest=60)
    assert [span.end for span in found] == [60, 120, 180, 200]


def test_a_short_rest_belongs_to_the_segment_before() -> None:
    assert [span.end for span in spans([1] * 20 + [2] * 3)] == [46]


def test_the_cut_is_in_the_pause() -> None:
    samples = np.frombuffer(sound((80, 0.5), (2, 0.001), (38, 0.5)), dtype=np.int16)
    assert 80 <= find_cut(samples) / SAMPLE_RATE <= 82
    # A pause before the last 60 s is too early.
    samples = np.frombuffer(sound((20, 0.5), (2, 0.0), (68, 0.5), (1, 0.01), (29, 0.5)), dtype=np.int16)
    assert 90 <= find_cut(samples) / SAMPLE_RATE <= 91


def test_silence() -> None:
    assert is_silent(np.zeros(SAMPLE_RATE * 10, dtype=np.int16), -40)
    assert is_silent(np.frombuffer(sound((5, 0.0), (0.2, 0.5), (5, 0.0)), dtype=np.int16), -40)
    assert not is_silent(np.frombuffer(sound((5, 0.0), (2, 0.1), (5, 0.0)), dtype=np.int16), -40)


@pytest.mark.parametrize(
    "head",
    [
        b"#EXTM3U\n#EXTINF:1,\nfile:///etc/passwd",
        b"ffconcat version 1.0\nfile /etc/passwd",
        b"<?xml?><MPD/>",
        b"",
        b"%PDF",
    ],
)
def test_playlists_are_not_media(service: Service, storage: Storage, head: bytes) -> None:
    assert detect_demuxer(head.ljust(1024, b" ")) is None


# --- with ffmpeg ----------------------------------------------------------------------------------------------------


@pytest.fixture(scope="module")
def lecture(tmp_path_factory: pytest.TempPathFactory) -> Path:
    """72 s with three slides (24 s each), speech-like sound in the first and last third, silence between."""
    folder = tmp_path_factory.mktemp("lecture")
    for n in range(3):
        (folder / f"{n}.png").write_bytes(picture(recorded(slide(n), n), "PNG"))
    (folder / "sound.raw").write_bytes(sound((24, 0.3), (24, 0.0), (24, 0.3)))
    ffmpeg(
        "-framerate", "1/24", "-i", str(folder / "%d.png"),
        "-f", "s16le", "-ar", "16000", "-ac", "1", "-i", str(folder / "sound.raw"),
        "-r", "10", "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-c:a", "aac",
        "-t", "72", str(folder / "lecture.mp4"),
    )  # fmt: skip
    return folder / "lecture.mp4"


def body(storage: Storage, content: bytes, **options: Any) -> dict[str, Any]:
    return {"source": {"url": storage.put(f"m{next(_names)}", content)}, **options}


@pytest.mark.media
def test_video(service: Service, storage: Storage, lecture: Path) -> None:
    meta, *lines, done = service.lines(
        "/v1/media",
        body(
            storage, lecture.read_bytes(), frames=FRAMES, audio={**AUDIO, "maxChunkSeconds": 24}, features=True,
            thumbnail={"maxWidth": 640, "quality": 75}, image={"when": "ALWAYS", "maxWidth": 1280, "quality": 80},
        ),
    )  # fmt: skip
    assert (meta["kind"], meta["hasVideo"], meta["hasAudio"]) == ("VIDEO", True, True)
    assert meta["durationSeconds"] == pytest.approx(72, abs=0.2)

    segments = [line for line in lines if line["type"] == "segment"]
    assert [segment["index"] for segment in segments] == [0, 1, 2]
    assert [segment["endSeconds"] for segment in segments] == pytest.approx([24, 48, 72], abs=1.1)
    assert segments[0]["startSeconds"] == 0
    assert all(a["endSeconds"] == b["startSeconds"] for a, b in itertools.pairwise(segments))
    assert (segments[0]["thumbnail"]["width"], segments[0]["thumbnail"]["height"]) == (640, 360)
    assert (segments[0]["image"]["width"], segments[0]["image"]["height"]) == (1280, 720)

    # The features find the slides, here compared with the original pages.
    from meitrex_docproc.pictures import encode_features

    pages = [{"id": str(n), "features": encode_features(slide(n))} for n in range(3)]
    left = [{"id": str(segment["index"]), "features": segment["features"]} for segment in segments]
    *matches, _ = service.lines("/v1/matches", {"left": left, "right": pages, "minInliers": 25})
    assert sorted((match["leftId"], match["rightId"]) for match in matches) == [
        ("0", "0"),
        ("1", "1"),
        ("2", "2"),
    ]

    chunks = [line for line in lines if line["type"] == "audio"]
    assert chunks[0]["startSeconds"] == 0
    assert chunks[-1]["endSeconds"] == pytest.approx(72, abs=0.2)
    assert all(a["endSeconds"] == b["startSeconds"] for a, b in itertools.pairwise(chunks))
    assert all(chunk["endSeconds"] - chunk["startSeconds"] <= 24 for chunk in chunks)
    assert any(chunk["silent"] for chunk in chunks)
    for chunk in chunks:
        assert ("data" in chunk) != chunk["silent"]
        if not chunk["silent"]:
            assert chunk["contentType"] == "audio/ogg"
            decoded = ffmpeg(
                "-i", "pipe:0", "-f", "s16le", "-ar", "16000", "pipe:1", stdin=base64.b64decode(chunk["data"])
            )
            assert len(decoded) / 32000 == pytest.approx(chunk["endSeconds"] - chunk["startSeconds"], abs=0.1)
    assert (done["segments"], done["audioChunks"], done["warnings"]) == (3, len(chunks), [])


@pytest.mark.media
def test_parts_can_be_skipped(service: Service, storage: Storage, lecture: Path) -> None:
    lines = service.lines("/v1/media", body(storage, lecture.read_bytes(), frames=None, audio=None))
    assert [line["type"] for line in lines] == ["meta", "done"]


@pytest.mark.media
def test_audio_file(service: Service, storage: Storage, tmp_path: Path) -> None:
    raw = sound((50, 0.3))
    source = ["-f", "s16le", "-ar", "16000", "-ac", "1", "-i", "pipe:0"]
    cover = tmp_path / "cover.png"
    cover.write_bytes(picture(slide(1, (320, 180)), "PNG"))
    with_cover = [*source, "-i", str(cover), "-map", "0", "-map", "1", "-disposition:v", "attached_pic"]
    for number, arguments in enumerate(
        (
            [*with_cover, "-c:v", "png", "-f", "mp3"],
            [*source, "-f", "wav"],
            [*source, "-c:a", "libopus", "-f", "ogg"],
            [*source, "-f", "flac"],
            [*source, "-f", "adts"],
            [*source, "-c:a", "aac", "-f", "ipod", "-movflags", "frag_keyframe"],
        )
    ):
        target = tmp_path / str(number)
        ffmpeg(*arguments, str(target), stdin=raw)
        options = {
            "frames": {**FRAMES, "maxSegmentSeconds": 20},
            "audio": AUDIO,
            "thumbnail": {"maxWidth": 64},
        }
        meta, *lines, done = service.lines("/v1/media", body(storage, target.read_bytes(), **options))
        assert (meta["kind"], meta["hasVideo"], meta["hasAudio"]) == ("AUDIO", False, True), arguments
        assert meta["durationSeconds"] == pytest.approx(50, abs=1)
        segments = [line for line in lines if line["type"] == "segment"]
        assert len(segments) == 3
        assert segments[0]["endSeconds"] == pytest.approx(meta["durationSeconds"] / 3, abs=0.01)
        assert segments[-1]["endSeconds"] == meta["durationSeconds"]
        assert (segments[0]["thumbnail"], segments[0]["image"], segments[0]["features"]) == (None, None, None)
        assert done["audioChunks"] == 1


@pytest.mark.media
def test_browser_recording_without_duration(service: Service, storage: Storage, lecture: Path) -> None:
    # Written to a pipe, WebM cannot go back and note its duration, as in MediaRecorder.
    content = ffmpeg("-i", str(lecture), "-t", "20", "-c:v", "copy", "-c:a", "libopus", "-f", "matroska", "pipe:1")
    meta, *lines, _ = service.lines("/v1/media", body(storage, content, frames=FRAMES, features=True))
    assert meta["durationSeconds"] == pytest.approx(20, abs=0.3)
    assert lines[-1]["endSeconds"] == meta["durationSeconds"]


@pytest.mark.media
def test_rotated_phone_video(service: Service, storage: Storage, lecture: Path, tmp_path: Path) -> None:
    target = tmp_path / "rotated.mp4"
    ffmpeg("-display_rotation", "90", "-i", str(lecture), "-t", "4", "-c", "copy", str(target))
    thumbnail = {"maxWidth": 360, "quality": 75}
    lines = service.lines("/v1/media", body(storage, target.read_bytes(), frames=FRAMES, thumbnail=thumbnail))
    assert (lines[1]["thumbnail"]["width"], lines[1]["thumbnail"]["height"]) == (360, 640)


@pytest.mark.media
def test_media_that_cannot_be_read(service: Service, storage: Storage, lecture: Path) -> None:
    long = body(storage, lecture.read_bytes(), limits={"maxBytes": 10**9, "maxSeconds": 60})
    assert service.error("/v1/media", long) == (413, "TOO_LARGE", False)
    broken = body(storage, lecture.read_bytes()[:200] + bytes(5000))
    assert service.error("/v1/media", broken) == (422, "CORRUPT", False)
    playlist = body(storage, b"#EXTM3U\n#EXTINF:1,\nfile:///etc/passwd\n")
    assert service.error("/v1/media", playlist) == (415, "UNSUPPORTED_TYPE", False)
