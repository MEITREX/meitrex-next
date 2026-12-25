"""The HTTP side of the contract."""

import asyncio
import contextlib
import os
from collections.abc import AsyncGenerator, Callable
from http import HTTPStatus
from pathlib import Path

import structlog
from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from prometheus_client import CONTENT_TYPE_LATEST, generate_latest
from starlette.exceptions import HTTPException
from starlette.responses import JSONResponse, Response

from meitrex_docproc import __version__
from meitrex_docproc._launch import landlock_version
from meitrex_docproc.documents import convert_to_pdf, process_document
from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.jobs import Job, Slots, single, stream
from meitrex_docproc.matches import check_features, process_matches
from meitrex_docproc.media import process_media
from meitrex_docproc.memory import container_mb, request_mb
from meitrex_docproc.middleware import GuardMiddleware, error_response
from meitrex_docproc.models import (
    ConversionRequest,
    ConversionResult,
    DocumentRequest,
    ErrorLine,
    MatchRequest,
    MediaRequest,
)
from meitrex_docproc.office import find_office, office_command
from meitrex_docproc.process import find_program, run_tool
from meitrex_docproc.settings import Settings
from meitrex_docproc.storage import new_client
from meitrex_docproc.work import Work

log = structlog.get_logger()


async def _version(work: Work, program: str | None, command: Callable[[str, Path], list[str]]) -> str | None:
    """The first line a program says about itself, asked for in the same confinement as real work."""
    if program is None:
        return None
    with work.directory() as home:
        async with asyncio.timeout(60):
            ran = await run_tool(command(program, home), home, work.limits(cpu_seconds=60))
    if ran.returncode != 0 or not ran.stdout.strip():
        log.error("program_broken", program=program, returncode=ran.returncode, stderr=ran.stderr[-500:])
        return None
    return ran.stdout.strip().splitlines()[0]


def create_app(settings: Settings) -> FastAPI:
    landlock = landlock_version() > 0
    # Without Landlock a request could reach the files of another one, so there is only one at a time.
    concurrent = settings.max_concurrent if landlock else 1
    work = Work(settings, new_client(), settings.memory_mb or request_mb(container_mb(), concurrent))
    slots = Slots(concurrent)
    versions: dict[str, str | None] = {"libreOffice": None, "ffmpeg": None}

    async def find_version(key: str, program: str | None, command: Callable[[str, Path], list[str]]) -> None:
        try:
            versions[key] = await _version(work, program, command)
        except Exception:
            log.exception("program_broken", program=key)
        if versions[key] is None:
            log.error("program_not_available", program=key)
        else:
            log.info("program_found", program=key, version=versions[key])

    async def find_versions() -> None:
        async with asyncio.TaskGroup() as group:
            group.create_task(find_version("ffmpeg", find_program("ffmpeg"), lambda path, _: [path, "-version"]))
            group.create_task(
                find_version("libreOffice", find_office(), lambda path, home: office_command(path, home, "--version"))
            )

    @contextlib.asynccontextmanager
    async def lifespan(_: FastAPI) -> AsyncGenerator[None]:
        work.prepare()
        if not landlock and settings.require_landlock:
            log.error("landlock_missing", hint="No file is processed. See DOCPROC_REQUIRE_LANDLOCK in the README.")
        elif not landlock:
            log.warning("landlock_missing", hint="Files are confined less, and requests are processed one at a time.")
        log.info("started", version=__version__, concurrent=concurrent, memory_mb=work.memory_mb)
        finding = asyncio.create_task(find_versions())
        try:
            yield
        finally:
            finding.cancel()
            await asyncio.gather(finding, return_exceptions=True)
            await work.client.aclose()

    app = FastAPI(title="MEITREX docproc", version=__version__, lifespan=lifespan, openapi_url=None)
    app.add_middleware(GuardMiddleware, token=settings.token.get_secret_value())

    @app.exception_handler(DocprocError)
    async def on_docproc_error(_: Request, error: DocprocError) -> Response:
        return error_response(error)

    @app.exception_handler(RequestValidationError)
    async def on_invalid_request(_: Request, error: RequestValidationError) -> Response:
        # Where and why, but not the value: it may be a presigned URL.
        first = error.errors()[0]
        where = ".".join(str(part) for part in first["loc"][1:])
        return error_response(DocprocError(ErrorCode.INVALID_REQUEST, f"{where}: {first['msg']}".lstrip(": ")))

    @app.exception_handler(HTTPException)
    async def on_http_error(_: Request, error: HTTPException) -> Response:
        message = f"{HTTPStatus(error.status_code).phrase}."
        body = ErrorLine.of(DocprocError(ErrorCode.INVALID_REQUEST, message))
        return JSONResponse(body.model_dump(mode="json", by_alias=True), error.status_code, error.headers)

    @app.exception_handler(Exception)
    async def on_unexpected_error(_: Request, __: Exception) -> Response:
        return error_response(DocprocError(ErrorCode.INTERNAL, "Unexpected error."))

    @app.get("/healthz")
    async def healthz() -> dict[str, str]:
        return {"status": "ok"}

    @app.get("/readyz")
    async def readyz() -> Response:
        ready = all(versions.values()) and os.access(settings.work_dir, os.W_OK)
        # No versions: this path is open, and they would tell which known error in a parser fits. They are in the log.
        return JSONResponse({"status": "ok" if ready else "unavailable"}, 200 if ready else 503)

    @app.get("/metrics")
    async def metrics() -> Response:
        return Response(generate_latest(), headers={"Content-Type": CONTENT_TYPE_LATEST})

    @app.post("/v1/documents")
    async def documents(request: DocumentRequest) -> Response:
        source = work.check(request.source.url)
        output = work.check(request.pdf_output.url) if request.pdf_output else None
        timeout = settings.document_timeout_seconds
        return await stream(Job("documents", slots, timeout, lambda: process_document(work, request, source, output)))

    @app.post("/v1/media")
    async def media(request: MediaRequest) -> Response:
        source = work.check(request.source.url)
        timeout = settings.media_timeout_seconds
        return await stream(Job("media", slots, timeout, lambda: process_media(work, request, source), long=True))

    @app.post("/v1/conversions/pdf")
    async def conversions(request: ConversionRequest, http_request: Request) -> ConversionResult:
        source, output = work.check(request.source.url), work.check(request.pdf_output.url)
        timeout = settings.document_timeout_seconds
        job = Job("conversions", slots, timeout, lambda: convert_to_pdf(work, request, source, output))
        return await single(job, http_request.receive)

    @app.post("/v1/matches")
    async def matches(request: MatchRequest) -> Response:
        await asyncio.to_thread(check_features, [*request.left, *request.right])
        # Two long recordings can take longer than any document, so the media limit applies.
        timeout = settings.media_timeout_seconds
        return await stream(Job("matches", slots, timeout, lambda: process_matches(work, request), long=True))

    return app
