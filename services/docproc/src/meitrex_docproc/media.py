"""``/v1/media``."""

import time
from collections.abc import AsyncGenerator

import httpx

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.models import AudioChunk, Finished, Line, MediaDone, MediaMeta, MediaRequest, Segment
from meitrex_docproc.process import find_program, run_worker
from meitrex_docproc.work import Work


async def process_media(work: Work, request: MediaRequest, source_url: httpx.URL) -> AsyncGenerator[Line]:
    started = time.monotonic()
    ffmpeg, ffprobe = find_program("ffmpeg"), find_program("ffprobe")
    if ffmpeg is None or ffprobe is None:
        raise DocprocError(ErrorCode.INTERNAL, "ffmpeg is not installed.")
    with work.directory() as home:
        # No extension: ffmpeg would take it as a hint for the format.
        source = home / "source"
        await work.fetch("media", source_url, source, request.limits.max_bytes)
        parameters: dict[str, object] = {
            "source": str(source),
            "ffmpeg": ffmpeg,
            "ffprobe": ffprobe,
            "request": request.model_dump(mode="json", exclude={"source"}),
        }
        segments = chunks = 0
        warnings: list[str] = []
        # The worker and one ffmpeg each for pictures and sound.
        limits = work.limits(work.settings.media_timeout_seconds, processes=3)
        async for line in run_worker("media", parameters, home, limits):
            match line:
                case MediaMeta():
                    pass
                case Segment():
                    segments += 1
                case AudioChunk():
                    chunks += 1
                case Finished():
                    warnings = line.warnings
                    continue
                case _:
                    raise DocprocError(ErrorCode.INTERNAL, "The media worker sent an unexpected line.")
            yield line
        seconds = round(time.monotonic() - started, 1)
        yield MediaDone(segments=segments, audio_chunks=chunks, seconds=seconds, warnings=warnings)
