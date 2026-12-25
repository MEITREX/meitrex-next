"""Text and pictures of the pages of a PDF.

PDFium is not thread-safe, so this is one process per document without threads.
"""

from collections.abc import Mapping
from pathlib import Path
from typing import Any

import pypdfium2 as pdfium
import pypdfium2.raw as pdfium_raw
from PIL import Image

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.models import DocumentRequest, Opened, Page, Picture
from meitrex_docproc.pictures import encode_features, encode_jpeg, scale_to_fit, wants_image, widest
from meitrex_docproc.text import clean, count_letters
from meitrex_docproc.workers.output import Output

#: Text of one page. A book page has 3,000 characters.
_MAX_TEXT = 200_000
#: Pixels of one rendered page; a normal one at 1,600 pixels width has 4 million.
_MAX_PIXELS = 24_000_000


def run(parameters: Mapping[str, Any], output: Output) -> list[str]:
    try:
        document = pdfium.PdfDocument(Path(parameters["source"]))
        page_count = len(document)
    except pdfium.PdfiumError as exc:
        if exc.err_code == pdfium_raw.FPDF_ERR_PASSWORD:
            raise DocprocError(ErrorCode.ENCRYPTED, "The PDF needs a password.") from exc
        raise DocprocError(ErrorCode.CORRUPT, "The PDF cannot be opened.") from exc
    if page_count == 0:
        raise DocprocError(ErrorCode.CORRUPT, "The PDF has no pages.")
    if "request" not in parameters:
        output.send(Opened(page_count=page_count))
        return []

    if page_count > parameters["maxPages"]:
        raise DocprocError(
            ErrorCode.TOO_LARGE, f"The document has {page_count} pages, {parameters['maxPages']} are allowed."
        )
    output.send(Opened(page_count=page_count))
    request = DocumentRequest.model_validate({"source": {"url": ""}, **parameters["request"]})
    titles = parameters["titles"]
    # If the PDF has other pages than the file has slides, no title can be assigned with certainty.
    if titles is None or len(titles) != page_count:
        titles = [None] * page_count
    unreadable = 0
    for index in range(page_count):
        page = _page(document, index, titles[index], request)
        unreadable += "PAGE_UNREADABLE" in page.warnings
        output.send(page)
    return [f"{unreadable}_PAGES_UNREADABLE"] if unreadable else []


def _page(document: pdfium.PdfDocument, index: int, title: str | None, request: DocumentRequest) -> Page:
    warnings: list[str] = []
    text = ""
    width, height = 595.0, 842.0
    picture_width = widest(request.thumbnail, request.image, request.features)
    picture: Image.Image | None = None
    try:
        page = document[index]
        width, height = page.get_size()
        # Bounded: text beside the page is not visible, so it is not reported either.
        text = clean(page.get_textpage().get_text_bounded())
        if picture_width:
            scale = min(scale_to_fit(width, height, picture_width), (_MAX_PIXELS / (width * height)) ** 0.5)
            picture = page.render(scale=scale, rev_byteorder=True).to_pil().convert("RGB")  # pyright: ignore[reportArgumentType]
        page.close()
    except (pdfium.PdfiumError, ZeroDivisionError, ValueError):
        # One broken page must not cost the others.
        warnings.append("PAGE_UNREADABLE")
    if len(text) > _MAX_TEXT:
        text = text[:_MAX_TEXT]
        warnings.append("TEXT_TRUNCATED")
    letters = count_letters(text)
    try:
        thumbnail, image, features = _pictures(picture or _white(picture_width), request, letters)
    except Exception:
        warnings = list({*warnings, "PAGE_UNREADABLE"})
        thumbnail, image, features = _pictures(_white(picture_width), request, letters)
    return Page(
        index=index,
        width=round(width, 2),
        height=round(height, 2),
        text=text,
        title=title,
        thumbnail=thumbnail,
        image=image,
        features=features,
        warnings=warnings,
    )


def _white(width: int) -> Image.Image:
    """Stands for a page that cannot be drawn. Without a wanted width nobody looks at it."""
    return Image.new("RGB", (max(1, width), max(1, round(width * 1.41))), "white")


def _pictures(
    picture: Image.Image, request: DocumentRequest, letters: int
) -> tuple[Picture | None, Picture | None, str | None]:
    return (
        encode_jpeg(picture, request.thumbnail) if request.thumbnail else None,
        encode_jpeg(picture, request.image) if request.image and wants_image(request.image, letters) else None,
        encode_features(picture) if request.features else None,
    )
