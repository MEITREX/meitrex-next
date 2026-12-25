"""One request in work: a producer of lines with a time limit, and the NDJSON answer made from it."""

import asyncio
import contextlib
import time
from collections.abc import AsyncGenerator, Callable
from typing import override

import structlog
from starlette.responses import Response
from starlette.types import Receive, Scope, Send

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.metrics import REQUESTS, RUNNING, SECONDS
from meitrex_docproc.models import ConversionResult, ErrorLine, Heartbeat, Line

log = structlog.get_logger()

#: The contract promises a line every 10 s.
HEARTBEAT_SECONDS = 5.0

type Lines = AsyncGenerator[Line | ConversionResult]


class Slots:
    """How many requests may be in work at once. Nobody waits: a full worker says so.

    Recordings may take hours, so one slot stays free for documents, if there is more than one.
    """

    def __init__(self, count: int) -> None:
        self._free = count
        self._free_for_long = max(1, count - 1)

    def take(self, long: bool) -> None:
        if self._free == 0 or (long and self._free_for_long == 0):
            raise DocprocError(ErrorCode.BUSY, "All workers are busy.")
        self._free -= 1
        self._free_for_long -= long
        RUNNING.inc()

    def give_back(self, long: bool) -> None:
        self._free += 1
        self._free_for_long += long
        RUNNING.dec()


class Job:
    """Runs a producer in a task of its own, so that the answer can send heartbeats while it works.

    ``lines`` is called only after a slot was found. The slot is given back when the producer has ended, which
    includes its child processes and temporary directory.
    """

    def __init__(
        self, endpoint: str, slots: Slots, timeout: float, lines: Callable[[], Lines], long: bool = False
    ) -> None:
        slots.take(long)
        self._long = long
        self._endpoint = endpoint
        self._slots = slots
        self._timeout = timeout
        # Small: a slow reader slows the producer down instead of filling the memory.
        self._queue: asyncio.Queue[Line | ConversionResult | None] = asyncio.Queue(maxsize=2)
        self._task = asyncio.create_task(self._run(lines))

    async def next(self, wait: float | None) -> Line | ConversionResult | None:
        """The next line, or None after the last one. TimeoutError when none came in time."""
        return await asyncio.wait_for(self._queue.get(), wait)

    async def close(self) -> None:
        self._task.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await self._task

    async def _run(self, lines: Callable[[], Lines]) -> None:
        started = time.monotonic()
        outcome = "CANCELLED"
        error: DocprocError | None = None
        try:
            async with asyncio.timeout(self._timeout), contextlib.aclosing(lines()) as produced:
                async for line in produced:
                    await self._queue.put(line)
            outcome = "OK"
        except DocprocError as exc:
            error = exc
        except TimeoutError:
            error = DocprocError(ErrorCode.TIMEOUT, f"Processing took longer than {self._timeout:.0f} s.")
        except Exception:
            log.exception("unexpected_error", endpoint=self._endpoint)
            error = DocprocError(ErrorCode.INTERNAL, "Unexpected error.")
        finally:
            outcome = error.code if error else outcome
            seconds = time.monotonic() - started
            self._slots.give_back(self._long)
            REQUESTS.labels(self._endpoint, outcome).inc()
            SECONDS.labels(self._endpoint).observe(seconds)
            log.info("request_finished", endpoint=self._endpoint, outcome=outcome, seconds=round(seconds, 2))
        if error:
            await self._queue.put(ErrorLine.of(error))
        await self._queue.put(None)


async def client_gone(receive: Receive) -> None:
    """Returns when the client has closed the connection. Only valid after the body was read."""
    while (await receive())["type"] != "http.disconnect":
        pass


def _encode(line: Line | ConversionResult) -> bytes:
    return line.model_dump_json(by_alias=True).encode() + b"\n"


class NdjsonResponse(Response):
    """Sends the lines of a job. However the answer ends, the job is stopped and cleaned up."""

    media_type = "application/x-ndjson"

    def __init__(self, job: Job, first: Line | ConversionResult | None) -> None:
        super().__init__(headers={"Cache-Control": "no-store", "X-Accel-Buffering": "no"})
        del self.headers["content-length"]
        self._job = job
        self._first = first

    @override
    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        body = asyncio.create_task(self._send(send))
        gone = asyncio.create_task(client_gone(receive))
        try:
            await asyncio.wait({body, gone}, return_when=asyncio.FIRST_COMPLETED)
            if body.done():
                await body
        finally:
            body.cancel()
            gone.cancel()
            await asyncio.gather(body, gone, return_exceptions=True)
            await self._job.close()

    async def _send(self, send: Send) -> None:
        await send({"type": "http.response.start", "status": self.status_code, "headers": self.raw_headers})
        line = self._first or await self._next()
        while line is not None:
            await send({"type": "http.response.body", "body": _encode(line), "more_body": True})
            line = await self._next()
        await send({"type": "http.response.body", "body": b"", "more_body": False})

    async def _next(self) -> Line | ConversionResult | None:
        try:
            return await self._job.next(HEARTBEAT_SECONDS)
        except TimeoutError:
            return Heartbeat()


async def stream(job: Job) -> Response:
    """The answer for a job. An error within the first seconds becomes an HTTP status instead of a line."""
    try:
        first = await job.next(HEARTBEAT_SECONDS)
    except TimeoutError:
        first = Heartbeat()
    except BaseException:
        await job.close()
        raise
    if isinstance(first, ErrorLine):
        await job.close()
        raise DocprocError(first.code, first.message)
    return NdjsonResponse(job, first)


async def single(job: Job, receive: Receive) -> ConversionResult:
    """The only result of a job, for the endpoint that answers with plain JSON."""
    result = asyncio.create_task(job.next(None))
    gone = asyncio.create_task(client_gone(receive))
    try:
        await asyncio.wait({result, gone}, return_when=asyncio.FIRST_COMPLETED)
        if not result.done():
            raise DocprocError(ErrorCode.INVALID_REQUEST, "The client has closed the connection.")
        line = result.result()
    finally:
        result.cancel()
        gone.cancel()
        await asyncio.gather(result, gone, return_exceptions=True)
        await job.close()
    if isinstance(line, ErrorLine):
        raise DocprocError(line.code, line.message)
    if not isinstance(line, ConversionResult):
        raise DocprocError(ErrorCode.INTERNAL, "The conversion ended without a result.")
    return line
