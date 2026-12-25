"""What the three kinds of work share: settings, storage client, temporary directories."""

import asyncio
import shutil
import tempfile
from collections.abc import Generator
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path

import httpx

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.metrics import SOURCE_BYTES
from meitrex_docproc.models import Finished, WorkerLine
from meitrex_docproc.process import Limits, run_worker
from meitrex_docproc.settings import Settings
from meitrex_docproc.storage import download
from meitrex_docproc.urls import check_url

_PREFIX = "job-"


@dataclass(frozen=True)
class Work:
    settings: Settings
    client: httpx.AsyncClient
    memory_mb: int

    def prepare(self) -> None:
        """Create the work directory and remove what a killed predecessor left there."""
        self.settings.work_dir.mkdir(mode=0o700, parents=True, exist_ok=True)
        for left_over in self.settings.work_dir.glob(f"{_PREFIX}*"):
            shutil.rmtree(left_over, ignore_errors=True)

    @contextmanager
    def directory(self) -> Generator[Path]:
        with tempfile.TemporaryDirectory(
            prefix=_PREFIX, dir=self.settings.work_dir, ignore_cleanup_errors=True
        ) as name:
            yield Path(name)

    def check(self, url: str) -> httpx.URL:
        return check_url(url, self.settings.allowed_urls)

    async def fetch(self, endpoint: str, url: httpx.URL, target: Path, max_bytes: int) -> int:
        limit = self.settings.media_timeout_seconds if endpoint == "media" else self.settings.document_timeout_seconds
        try:
            # Less than the request has, so that a slow storage is not taken for a file that needs too long.
            async with asyncio.timeout(limit / 2):
                size = await download(self.client, url, target, max_bytes)
        except TimeoutError:
            raise DocprocError(ErrorCode.SOURCE_UNAVAILABLE, "The storage took too long to send the source.") from None
        SOURCE_BYTES.labels(endpoint).inc(size)
        if size == 0:
            raise DocprocError(ErrorCode.CORRUPT, "The file is empty.")
        return size

    def limits(self, cpu_seconds: float, processes: int = 1) -> Limits:
        """For one of ``processes`` that share the memory of the request."""
        return Limits(self.memory_mb // processes, self.settings.output_mb, cpu_seconds, self.settings.require_landlock)


async def last_answer(name: str, parameters: dict[str, object], home: Path, limits: Limits) -> WorkerLine:
    """The one answer of a worker that gives one answer."""
    answer: WorkerLine | None = None
    async for line in run_worker(name, parameters, home, limits):
        if not isinstance(line, Finished):
            answer = line
    if answer is None:
        raise DocprocError(ErrorCode.INTERNAL, f"The {name} worker gave no answer.")
    return answer
