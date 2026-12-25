"""``/v1/documents`` and ``/v1/conversions/pdf``."""

import time
from collections.abc import AsyncGenerator
from pathlib import Path

import httpx

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.models import (
    ConversionRequest,
    ConversionResult,
    DocumentDone,
    DocumentMeta,
    DocumentRequest,
    Finished,
    Inspected,
    Line,
    Opened,
    Page,
)
from meitrex_docproc.office import office_to_pdf
from meitrex_docproc.process import run_worker
from meitrex_docproc.storage import upload_pdf
from meitrex_docproc.work import Work, last_answer


async def _inspect(work: Work, source: Path, home: Path) -> Inspected:
    answer = await last_answer("inspect", {"source": str(source)}, home, work.limits(cpu_seconds=60))
    if not isinstance(answer, Inspected):
        raise DocprocError(ErrorCode.INTERNAL, "The inspect worker gave a wrong answer.")
    return answer


async def process_document(
    work: Work, request: DocumentRequest, source_url: httpx.URL, output_url: httpx.URL | None
) -> AsyncGenerator[Line]:
    started = time.monotonic()
    limits = work.limits(work.settings.document_timeout_seconds)
    with work.directory() as home:
        source = home / "source"
        size = await work.fetch("documents", source_url, source, request.limits.max_bytes)
        what = await _inspect(work, source, home)
        converted = what.kind == "OFFICE"
        if converted:
            source = await office_to_pdf(source, what, home, limits)
            size = source.stat().st_size

        parameters: dict[str, object] = {
            "source": str(source),
            "maxPages": request.limits.max_pages,
            "titles": what.titles,
            "request": request.model_dump(mode="json", include={"thumbnail", "image", "features"}),
        }
        worker = "image" if what.kind == "IMAGE" else "pdf"
        pages = 0
        warnings = list(what.warnings)
        async for line in run_worker(worker, parameters, home, limits):
            match line:
                case Opened():
                    if converted and output_url:
                        await upload_pdf(work.client, output_url, source)
                    yield DocumentMeta(
                        page_count=line.page_count,
                        converted=converted,
                        pdf_bytes=None if what.kind == "IMAGE" else size,
                    )
                case Page():
                    pages += 1
                    yield line
                case Finished():
                    warnings += line.warnings
                case _:
                    raise DocprocError(ErrorCode.INTERNAL, "The page worker sent an unexpected line.")
        yield DocumentDone(pages=pages, seconds=round(time.monotonic() - started, 1), warnings=warnings)


async def convert_to_pdf(
    work: Work, request: ConversionRequest, source_url: httpx.URL, output_url: httpx.URL
) -> AsyncGenerator[ConversionResult]:
    limits = work.limits(work.settings.document_timeout_seconds)
    with work.directory() as home:
        source = home / "source"
        await work.fetch("conversions", source_url, source, request.limits.max_bytes)
        what = await _inspect(work, source, home)
        if what.kind == "IMAGE":
            raise DocprocError(ErrorCode.UNSUPPORTED_TYPE, "Pictures are not converted to PDF.")
        if what.kind == "OFFICE":
            source = await office_to_pdf(source, what, home, limits)
        # Opening it is the check that it is a PDF others can open; a PDF as the source is stored as it is.
        opened = await last_answer("pdf", {"source": str(source)}, home, limits)
        if not isinstance(opened, Opened):
            raise DocprocError(ErrorCode.INTERNAL, "The pdf worker gave a wrong answer.")
        size = await upload_pdf(work.client, output_url, source)
        yield ConversionResult(page_count=opened.page_count, bytes=size)
