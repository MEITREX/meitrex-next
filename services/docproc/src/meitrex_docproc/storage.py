"""Reading and writing objects through presigned URLs."""

import asyncio
from collections.abc import AsyncIterator
from pathlib import Path

import httpx

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.models import MIB


def new_client() -> httpx.AsyncClient:
    # trust_env=False: neither proxies nor ~/.netrc may redirect these requests or add credentials to them.
    return httpx.AsyncClient(
        follow_redirects=False,
        trust_env=False,
        timeout=httpx.Timeout(60, connect=10),
        headers={"User-Agent": "meitrex-docproc", "Accept-Encoding": "identity"},
    )


async def download(client: httpx.AsyncClient, url: httpx.URL, target: Path, max_bytes: int) -> int:
    too_large = DocprocError(ErrorCode.TOO_LARGE, f"The file is larger than {max_bytes} bytes.")
    size = 0
    try:
        async with client.stream("GET", url) as response:
            if response.status_code != 200:
                raise DocprocError(
                    ErrorCode.SOURCE_UNAVAILABLE,
                    f"The storage answered {response.status_code} for the source.",
                )
            declared = response.headers.get("content-length", "")
            if declared.isdigit() and int(declared) > max_bytes:
                raise too_large
            with target.open("xb") as file:
                # Raw: a content encoding is not undone, so a small answer cannot become a huge file.
                async for chunk in response.aiter_raw(MIB):
                    size += len(chunk)
                    if size > max_bytes:
                        raise too_large
                    await asyncio.to_thread(file.write, chunk)
    except (httpx.HTTPError, httpx.InvalidURL) as exc:
        raise DocprocError(
            ErrorCode.SOURCE_UNAVAILABLE, f"The source could not be read ({type(exc).__name__})."
        ) from exc
    return size


async def upload_pdf(client: httpx.AsyncClient, url: httpx.URL, source: Path) -> int:
    size = source.stat().st_size  # noqa: ASYNC240

    async def chunks() -> AsyncIterator[bytes]:
        with source.open("rb") as file:
            while chunk := await asyncio.to_thread(file.read, MIB):
                yield chunk

    try:
        # The length is set by hand because S3 does not take chunked uploads.
        headers = {"Content-Type": "application/pdf", "Content-Length": str(size)}
        response = await client.put(url, content=chunks(), headers=headers)
    except (httpx.HTTPError, httpx.InvalidURL) as exc:
        raise DocprocError(
            ErrorCode.OUTPUT_UNAVAILABLE, f"The PDF could not be stored ({type(exc).__name__})."
        ) from exc
    if not response.is_success:
        raise DocprocError(ErrorCode.OUTPUT_UNAVAILABLE, f"The storage answered {response.status_code} for the PDF.")
    return size
