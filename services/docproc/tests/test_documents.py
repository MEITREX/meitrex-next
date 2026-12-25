"""``/v1/documents`` and ``/v1/conversions/pdf``."""

import asyncio
import base64
import io
import itertools
import zipfile
from pathlib import Path
from typing import Any

import pytest
import xlsxwriter
from PIL import Image

from conftest import Service, StartService, Storage
from files import compound, docx, odt, pdf, picture, pptx, slide
from meitrex_docproc.errors import DocprocError
from meitrex_docproc.features import check
from meitrex_docproc.process import Limits, run_worker

_names = itertools.count()


def request(storage: Storage, content: bytes, **options: Any) -> dict[str, Any]:
    # A misleading name and type: only the content counts.
    source = {
        "url": storage.put(f"d{next(_names)}", content),
        "fileName": "x.exe",
        "contentType": "text/html",
    }
    return {"source": source, **options}


def opened(picture: dict[str, Any]) -> Image.Image:
    image = Image.open(io.BytesIO(base64.b64decode(picture["data"])))
    assert picture["contentType"] == "image/jpeg"
    assert image.format == "JPEG"
    assert image.size == (picture["width"], picture["height"])
    return image


def test_pdf(service: Service, storage: Storage) -> None:
    content = pdf(["Hash tables\nBuckets (and) chains für alle", "7"])
    meta, first, second, done = service.lines(
        "/v1/documents",
        request(
            storage,
            content,
            thumbnail={"maxWidth": 320, "quality": 75},
            image={"when": "NO_TEXT", "maxWidth": 1600, "quality": 80},
            features=True,
        ),
    )
    assert meta == {
        "type": "meta",
        "kind": "DOCUMENT",
        "pageCount": 2,
        "converted": False,
        "pdfBytes": len(content),
    }
    assert (first["index"], second["index"]) == (0, 1)
    assert (first["width"], first["height"]) == (960.0, 540.0)
    assert first["text"] == "Hash tables\nBuckets (and) chains für alle"
    assert first["title"] is None
    assert first["warnings"] == []
    assert first["image"] is None
    assert opened(first["thumbnail"]).size == (320, 180)
    assert opened(second["image"]).size == (1600, 900)
    assert check(base64.b64decode(first["features"])) > 100
    assert (done["type"], done["pages"], done["warnings"]) == ("done", 2, [])


def test_only_what_was_asked_for(service: Service, storage: Storage) -> None:
    page = service.lines("/v1/documents", request(storage, pdf(["text"])))[1]
    assert (page["thumbnail"], page["image"], page["features"]) == (None, None, None)
    image = {"when": "ALWAYS", "maxWidth": 100, "quality": 80}
    page = service.lines("/v1/documents", request(storage, pdf(["text " * 30]), image=image))[1]
    assert opened(page["image"]).width == 100


def test_split_words_are_joined(service: Service, storage: Storage) -> None:
    page = service.lines("/v1/documents", request(storage, pdf(["Such-\nbaum,\x07 Client-\nServer"])))[1]
    assert page["text"] == "Suchbaum, Client-Server"


@pytest.mark.parametrize("image_format", ["PNG", "JPEG", "GIF", "BMP", "TIFF", "WEBP"])
def test_pictures(service: Service, storage: Storage, image_format: str) -> None:
    content = picture(slide(1, (800, 450)), image_format)
    options = {"thumbnail": {"maxWidth": 640, "quality": 75}, "features": True}
    image = {"when": "NO_TEXT", "maxWidth": 1600, "quality": 80}
    meta, page, done = service.lines("/v1/documents", request(storage, content, image=image, **options))
    assert (meta["pageCount"], meta["converted"], meta["pdfBytes"]) == (1, False, None)
    assert (page["width"], page["height"], page["text"]) == (800, 450, "")
    assert opened(page["thumbnail"]).size == (640, 360)
    # Never enlarged.
    assert opened(page["image"]).size == (800, 450)
    assert done["pages"] == 1


def test_transparent_pictures_are_shown_on_white(service: Service, storage: Storage) -> None:
    content = picture(Image.new("RGBA", (64, 64), (0, 0, 0, 0)), "PNG")
    page = service.lines("/v1/documents", request(storage, content, thumbnail={"maxWidth": 64, "quality": 75}))[1]
    assert opened(page["thumbnail"]).getpixel((32, 32)) == (255, 255, 255)


FIB_ENCRYPTED = bytes(11) + b"\x01"
FILE_PASS = bytes.fromhex("0908100000060500aabbccdd0000000000000000") + bytes.fromhex("2f000600010000000000")
BROKEN_PDF_BODY = b"%PDF-1.7\n" + b"garbage " * 100


def zip_of(**parts: bytes) -> bytes:
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w") as archive:
        for name, content in parts.items():
            archive.writestr(name, content)
    return out.getvalue()


@pytest.mark.parametrize(
    ("content", "status", "code"),
    [
        pytest.param(pdf(["secret"], password="pw"), 422, "ENCRYPTED", id="encrypted PDF"),
        pytest.param(compound({"EncryptedPackage": b"x", "EncryptionInfo": b"x"}), 422, "ENCRYPTED", id="OOXML"),
        pytest.param(compound({"WordDocument": FIB_ENCRYPTED}), 422, "ENCRYPTED", id="encrypted doc"),
        pytest.param(compound({"Workbook": FILE_PASS}), 422, "ENCRYPTED", id="encrypted xls"),
        pytest.param(
            compound({"PowerPoint Document": b"x", "Current User": bytes(12) + b"\xdf\xc4\xd1\xf3"}),
            422, "ENCRYPTED", id="encrypted ppt",
        ),
        pytest.param(odt("secret", encrypted=True), 422, "ENCRYPTED", id="encrypted odt"),
        pytest.param(BROKEN_PDF_BODY, 422, "CORRUPT", id="broken PDF"),
        pytest.param(picture(slide(1), "PNG")[:3000], 422, "CORRUPT", id="cut PNG"),
        pytest.param(pptx([("a", "b")])[:2000], 422, "CORRUPT", id="cut PPTX"),
        pytest.param(compound({})[:600], 422, "CORRUPT", id="cut compound file"),
        pytest.param(b"", 422, "CORRUPT", id="empty"),
        pytest.param(b"#!/bin/sh\necho hello", 415, "UNSUPPORTED_TYPE", id="script"),
        pytest.param(b"<svg xmlns='http://www.w3.org/2000/svg'/>", 415, "UNSUPPORTED_TYPE", id="svg"),
        pytest.param(zip_of(a=b"b"), 415, "UNSUPPORTED_TYPE", id="other zip"),
        pytest.param(compound({"Other": b"x"}), 415, "UNSUPPORTED_TYPE", id="other compound file"),
        pytest.param(b"\x1a\x45\xdf\xa3" + bytes(100), 415, "UNSUPPORTED_TYPE", id="video"),
    ],
)  # fmt: skip
def test_files_that_cannot_be_read(service: Service, storage: Storage, content: bytes, status: int, code: str) -> None:
    assert service.error("/v1/documents", request(storage, content)) == (status, code, False)


def test_limits(service: Service, storage: Storage) -> None:
    content = pdf(["a", "b", "c"])
    many = request(storage, content, limits={"maxBytes": 10**6, "maxPages": 2})
    assert service.error("/v1/documents", many) == (413, "TOO_LARGE", False)
    large = request(storage, content, limits={"maxBytes": len(content) - 1, "maxPages": 9})
    assert service.error("/v1/documents", large) == (413, "TOO_LARGE", False)
    exact = request(storage, content, limits={"maxBytes": len(content), "maxPages": 3})
    assert service.lines("/v1/documents", exact)[-1]["pages"] == 3


def test_too_many_pixels(service: Service, storage: Storage) -> None:
    content = picture(Image.new("1", (20000, 20000)), "PNG")
    assert len(content) < 100_000
    assert service.error("/v1/documents", request(storage, content)) == (413, "TOO_LARGE", False)


@pytest.mark.parametrize("size", [(200, 40_000), (40_000, 200), (30, 70_000)])
def test_extreme_shapes(service: Service, storage: Storage, size: tuple[int, int]) -> None:
    options = {"thumbnail": {"maxWidth": 640}, "image": {"when": "ALWAYS", "maxWidth": 1600}, "features": True}
    contents = [picture(Image.new("L", size, 200), "PNG")]
    if max(size) < 50_000:
        contents.append(pdf(["a", "b"], size=(max(1, size[0] // 20), max(1, size[1] // 20))))
    for content in contents:
        _, page, *_, done = service.lines("/v1/documents", request(storage, content, **options))
        for name, width in (("thumbnail", 640), ("image", 1600)):
            shown = opened(page[name])
            assert shown.width <= width
            assert shown.height <= 4 * width
        assert (page["warnings"], done["warnings"]) == ([], [])


def test_a_worker_that_fails_on_a_file_is_not_asked_again(tmp_path: Path) -> None:
    async def lines() -> None:
        # No request in the parameters: an error nobody has thought of.
        parameters = {"source": str(tmp_path / "x")}
        async for _ in run_worker("image", parameters, tmp_path, Limits(memory_mb=512, output_mb=16, cpu_seconds=30)):
            pass

    with pytest.raises(DocprocError) as error:
        asyncio.run(lines())
    assert (error.value.code, error.value.code.retryable) == ("CORRUPT", False)


def test_a_missing_source(service: Service, storage: Storage) -> None:
    body = {"source": {"url": storage.link("missing")}}
    assert service.error("/v1/documents", body) == (502, "SOURCE_UNAVAILABLE", True)


def test_pdf_as_the_source_of_a_conversion(service: Service, storage: Storage) -> None:
    content = pdf(["a", "b"])
    body = request(storage, content, pdfOutput={"url": storage.link("copy.pdf")})
    response = service.client.post("/v1/conversions/pdf", json=body)
    assert (response.status_code, response.json()) == (200, {"pageCount": 2, "bytes": len(content)})
    assert storage.objects["/bucket/copy.pdf"] == content
    assert storage.headers["/bucket/copy.pdf"]["Content-Type"] == "application/pdf"


def test_storage_that_takes_nothing(service: Service, storage: Storage) -> None:
    storage.answers["/bucket/readonly.pdf"] = 403
    body = request(storage, pdf(["a"]), pdfOutput={"url": storage.link("readonly.pdf")})
    assert service.error("/v1/conversions/pdf", body) == (502, "OUTPUT_UNAVAILABLE", True)
    body = request(storage, picture(slide(1), "PNG"), pdfOutput={"url": storage.link("p.pdf")})
    assert service.error("/v1/conversions/pdf", body) == (415, "UNSUPPORTED_TYPE", False)


# --- with LibreOffice -----------------------------------------------------------------------------------------------


@pytest.mark.office
def test_pptx(service: Service, storage: Storage) -> None:
    content = pptx([("Hash  tables", "Buckets"), ("Hidden", "x"), ("", "No title")], notes="for me", hidden=[1])
    body = request(
        storage,
        content,
        pdfOutput={"url": storage.link("slides.pdf")},
        thumbnail={"maxWidth": 640, "quality": 75},
    )
    before = len(storage.requests)
    meta, first, second, done = service.lines("/v1/documents", body)
    stored = storage.objects["/bucket/slides.pdf"]
    assert stored.startswith(b"%PDF-")
    assert meta["converted"] is True
    assert (meta["pageCount"], meta["pdfBytes"]) == (2, len(stored))
    assert [first["title"], second["title"]] == ["Hash tables", None]
    assert "Buckets" in first["text"]
    assert first["width"] / first["height"] == pytest.approx(16 / 9, abs=0.01)
    assert opened(first["thumbnail"]).width == 640
    assert done["warnings"] == ["NOTES_IGNORED", "HIDDEN_SLIDES_IGNORED"]
    assert "for me" not in str((meta, first, second, done))
    assert [method for method, _ in storage.requests[before:]] == ["GET", "PUT"]


@pytest.mark.office
def test_other_office_formats(service: Service, storage: Storage) -> None:
    sheet = io.BytesIO()
    with xlsxwriter.Workbook(sheet) as workbook:
        workbook.add_worksheet().write(0, 0, "Marker text")
    rtf = rb"{\rtf1\ansi Marker text}"
    for content in (docx("Marker text"), odt("Marker text"), sheet.getvalue(), rtf):
        meta, page, _ = service.lines("/v1/documents", request(storage, content))
        assert (meta["converted"], meta["pageCount"]) == (True, 1)
        assert "Marker text" in page["text"]


@pytest.mark.office
def test_a_conversion_for_others(service: Service, storage: Storage) -> None:
    body = request(storage, docx("Submission"), pdfOutput={"url": storage.link("submission.pdf")})
    answer = service.client.post("/v1/conversions/pdf", json=body).json()
    assert answer == {"pageCount": 1, "bytes": len(storage.objects["/bucket/submission.pdf"])}


@pytest.mark.office
def test_nothing_linked_is_loaded(service: Service, storage: Storage, tmp_path: Any) -> None:
    secret = tmp_path / "secret.png"
    Image.new("RGB", (100, 100), "red").save(secret)
    remote = storage.put("tracker.png", secret.read_bytes())
    for target in (secret.as_uri(), remote):
        before = storage.requests.copy()
        body = request(storage, docx("Hello", linked_picture=target), thumbnail={"maxWidth": 400, "quality": 90})
        page = service.lines("/v1/documents", body)[1]
        colours = opened(page["thumbnail"]).convert("RGB").getcolors(10**6) or []
        assert colours
        for _, colour in colours:
            assert isinstance(colour, tuple)
            assert not (colour[0] > 200 and colour[1] < 60)
        assert "/bucket/tracker.png" not in [path for _, path in storage.requests[len(before) :]]


@pytest.mark.office
def test_linked_text_stays_as_it_was_stored(service: Service, storage: Storage, tmp_path: Path) -> None:
    target = tmp_path / "target.odt"
    target.write_bytes(odt("FOREIGN"))
    remote = storage.put("target.odt", target.read_bytes())
    for link in (target.as_uri(), remote):
        before = len(storage.requests)
        page = service.lines("/v1/documents", request(storage, odt("Own", linked=link)))[1]
        assert "stored section" in page["text"]
        assert "stored field" in page["text"]
        assert "FOREIGN" not in page["text"]
        assert "/bucket/target.odt" not in [path for _, path in storage.requests[before:]]


@pytest.mark.office
def test_a_failed_conversion(service: Service, storage: Storage) -> None:
    content = zip_of(**{"[Content_Types].xml": b"nonsense", "word/document.xml": b"nonsense"})
    assert service.error("/v1/documents", request(storage, content)) == (422, "CONVERSION_FAILED", False)


@pytest.mark.office
def test_time_limit_of_a_conversion(start_service: StartService, storage: Storage) -> None:
    service = start_service(document_timeout_seconds=1)
    content = pptx([(f"Slide {n}", "text " * 100) for n in range(150)])
    assert service.error("/v1/documents", request(storage, content)) == (504, "TIMEOUT", False)
    service.wait_until_idle()
