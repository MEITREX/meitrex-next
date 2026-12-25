"""Builds the small files the tests work with. Nothing here comes from elsewhere."""

import hashlib
import io
import struct
import subprocess
import zipfile
from collections.abc import Sequence
from typing import Any

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from pptx import Presentation
from pptx.util import Inches

_WORDS = [
    "hash",
    "table",
    "bucket",
    "collision",
    "probing",
    "chain",
    "load",
    "factor",
    "resize",
    "amortised",
    "insert",
    "lookup",
    "delete",
    "tree",
    "heap",
    "graph",
    "edge",
    "vertex",
    "path",
    "queue",
    "stack",
    "array",
    "pointer",
    "sorting",
    "merge",
    "pivot",
    "stable",
    "recursion",
    "invariant",
    "proof",
    "bound",
    "lower",
    "upper",
    "random",
    "expected",
    "worst",
    "average",
    "memory",
    "cache",
    "locality",
    "block",
    "index",
    "key",
    "value",
    "record",
    "schema",
    "join",
    "query",
    "plan",
    "cost",
]


# --- PDF ------------------------------------------------------------------------------------------------------------


def pdf(pages: Sequence[str], size: tuple[int, int] = (960, 540), password: str | None = None) -> bytes:
    """A PDF with one text per page, line breaks included. With a password it is encrypted with 40-bit RC4."""
    file_id = hashlib.md5(b"docproc").digest()
    key = _pdf_key(password, file_id) if password is not None else None
    objects: list[bytes] = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [%s] /Count %d >>"
        % (b" ".join(b"%d 0 R" % (4 + 2 * n) for n in range(len(pages))), len(pages)),
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
    ]
    for number, text in enumerate(pages):
        lines = b"".join(
            b"(%s) Tj 0 -30 Td " % line.replace("(", "\\(").replace(")", "\\)").encode("cp1252")
            for line in text.split("\n")
        )
        content = b"BT /F1 24 Tf 60 %d Td %sET" % (size[1] - 80, lines)
        if key is not None:
            object_key = hashlib.md5(key + struct.pack("<I", 5 + 2 * number)[:3] + b"\0\0").digest()[:10]
            content = _rc4(object_key, content)
        objects.append(
            b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %d %d] /Contents %d 0 R "
            b"/Resources << /Font << /F1 3 0 R >> >> >>" % (*size, 5 + 2 * number)
        )
        objects.append(b"<< /Length %d >>\nstream\n%s\nendstream" % (len(content), content))
    trailer = b"/Root 1 0 R /ID [<%s> <%s>]" % (file_id.hex().encode(), file_id.hex().encode())
    if password is not None and key is not None:
        objects.append(
            b"<< /Filter /Standard /V 1 /R 2 /P -4 /O <%s> /U <%s> >>"
            % (_pdf_owner(password).hex().encode(), _rc4(key, _PAD).hex().encode())
        )
        trailer += b" /Encrypt %d 0 R" % len(objects)

    out = io.BytesIO(b"%PDF-1.4\n")
    out.seek(0, io.SEEK_END)
    offsets: list[int] = []
    for number, body in enumerate(objects, start=1):
        offsets.append(out.tell())
        out.write(b"%d 0 obj\n%s\nendobj\n" % (number, body))
    start = out.tell()
    out.write(b"xref\n0 %d\n0000000000 65535 f \n" % (len(objects) + 1))
    out.write(b"".join(b"%010d 00000 n \n" % offset for offset in offsets))
    out.write(b"trailer << /Size %d %s >>\nstartxref\n%d\n%%%%EOF\n" % (len(objects) + 1, trailer, start))
    return out.getvalue()


_PAD = bytes.fromhex("28bf4e5e4e758a4164004e56fffa01082e2e00b6d0683e802f0ca9fe6453697a")


def _rc4(key: bytes, data: bytes) -> bytes:
    state = list(range(256))
    j = 0
    for i in range(256):
        j = (j + state[i] + key[i % len(key)]) % 256
        state[i], state[j] = state[j], state[i]
    i = j = 0
    out = bytearray()
    for byte in data:
        i = (i + 1) % 256
        j = (j + state[i]) % 256
        state[i], state[j] = state[j], state[i]
        out.append(byte ^ state[(state[i] + state[j]) % 256])
    return bytes(out)


def _pdf_owner(password: str) -> bytes:
    padded = (password.encode() + _PAD)[:32]
    return _rc4(hashlib.md5(padded).digest()[:5], padded)


def _pdf_key(password: str, file_id: bytes) -> bytes:
    padded = (password.encode() + _PAD)[:32]
    return hashlib.md5(padded + _pdf_owner(password) + struct.pack("<i", -4) + file_id).digest()[:5]


# --- Office ---------------------------------------------------------------------------------------------------------


def pptx(slides: Sequence[tuple[str, str]], notes: str = "", hidden: Sequence[int] = ()) -> bytes:
    """Slides with title and text. Notes go to the first slide."""
    presentation: Any = Presentation()
    presentation.slide_width, presentation.slide_height = Inches(13.333), Inches(7.5)
    for index, (title, body) in enumerate(slides):
        slide = presentation.slides.add_slide(presentation.slide_layouts[1])
        slide.shapes.title.text = title
        slide.placeholders[1].text = body
        if index in hidden:
            slide.element.set("show", "0")
        if notes and index == 0:
            slide.notes_slide.notes_text_frame.text = notes
    out = io.BytesIO()
    presentation.save(out)
    return out.getvalue()


def _package(parts: dict[str, str | bytes]) -> bytes:
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, content in parts.items():
            archive.writestr(name, content)
    return out.getvalue()


_W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
_REL = "http://schemas.openxmlformats.org/package/2006/relationships"


def docx(text: str, linked_picture: str | None = None) -> bytes:
    """A Word document, on request with a picture that is only linked and would have to be loaded."""
    picture = ""
    if linked_picture:
        picture = (
            '<w:p><w:r><w:drawing><wp:inline xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/'
            'wordprocessingDrawing"><wp:extent cx="3000000" cy="3000000"/><wp:docPr id="1" name="p"/>'
            '<a:graphic xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:graphicData '
            'uri="http://schemas.openxmlformats.org/drawingml/2006/picture"><pic:pic xmlns:pic="http://schemas.'
            'openxmlformats.org/drawingml/2006/picture"><pic:nvPicPr><pic:cNvPr id="1" name="p"/><pic:cNvPicPr/>'
            f'</pic:nvPicPr><pic:blipFill><a:blip xmlns:r="{_R}" r:link="rId9"/><a:stretch><a:fillRect/>'
            '</a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="3000000" cy="3000000"/>'
            '</a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData>'
            "</a:graphic></wp:inline></w:drawing></w:r></w:p>"
        )
    parts: dict[str, str | bytes] = {
        "[Content_Types].xml": (
            '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" '
            'ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" '
            'ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.'
            'openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>'
        ),
        "_rels/.rels": (
            f'<Relationships xmlns="{_REL}"><Relationship Id="rId1" Type="{_R}/officeDocument" '
            'Target="word/document.xml"/></Relationships>'
        ),
        "word/document.xml": (
            f'<w:document xmlns:w="{_W}"><w:body><w:p><w:r><w:t>{text}</w:t></w:r></w:p>{picture}</w:body></w:document>'
        ),
    }
    if linked_picture:
        parts["word/_rels/document.xml.rels"] = (
            f'<Relationships xmlns="{_REL}"><Relationship Id="rId9" Type="{_R}/image" Target="{linked_picture}" '
            'TargetMode="External"/></Relationships>'
        )
    return _package(parts)


def odt(text: str, encrypted: bool = False, linked: str | None = None) -> bytes:
    """A text document, on request with a section and a DDE field whose content comes from ``linked``."""
    media_type = "application/vnd.oasis.opendocument.text"
    names = "urn:oasis:names:tc:opendocument:xmlns:"
    secret = "<manifest:encryption-data/>" if encrypted else ""
    declared = links = ""
    if linked:
        declared = (
            '<text:dde-connection-decls><text:dde-connection-decl office:name="D" office:dde-application="soffice" '
            f'office:dde-topic="{linked}" office:dde-item="Section1" office:automatic-update="true"/>'
            "</text:dde-connection-decls>"
        )
        links = (
            f'<text:section text:name="S"><text:section-source xlink:type="simple" xlink:href="{linked}" '
            'text:filter-name="writer8"/><text:p>stored section</text:p></text:section>'
            '<text:p><text:dde-connection text:connection-name="D">stored field</text:dde-connection></text:p>'
        )
    return _package(
        {
            "mimetype": media_type,
            "content.xml": (
                f'<office:document-content xmlns:office="{names}office:1.0" xmlns:text="{names}text:1.0" '
                'xmlns:xlink="http://www.w3.org/1999/xlink" '
                f'office:version="1.2"><office:body><office:text>{declared}<text:p>{text}</text:p>{links}'
                "</office:text></office:body>"
                "</office:document-content>"
            ),
            "META-INF/manifest.xml": (
                f'<manifest:manifest xmlns:manifest="{names}manifest:1.0" manifest:version="1.2">'
                f'<manifest:file-entry manifest:full-path="/" manifest:media-type="{media_type}"/>'
                f'<manifest:file-entry manifest:full-path="content.xml" manifest:media-type="text/xml">{secret}'
                "</manifest:file-entry></manifest:manifest>"
            ),
        }
    )


def compound(streams: dict[str, bytes]) -> bytes:
    """An OLE compound file, the container of Office 97-2003 files and of encrypted OOXML files."""
    end, free, sector = 0xFFFFFFFE, 0xFFFFFFFF, 512
    # Streams below 4096 bytes would need the mini stream, so all are padded.
    data = {name: content.ljust(4096, b"\0") for name, content in streams.items()}
    entries_per_sector = 4
    directory_sectors = -(-(len(data) + 1) // entries_per_sector)
    table = [0xFFFFFFFD] + [n + 2 for n in range(directory_sectors - 1)] + [end]
    entries = [_entry("Root Entry", 5, child=1, start=end, size=0)]
    body = b""
    for number, (name, content) in enumerate(data.items(), start=1):
        count = -(-len(content) // sector)
        first = len(table)
        table += [first + n + 1 for n in range(count - 1)] + [end]
        body += content.ljust(count * sector, b"\0")
        right = number + 1 if number < len(data) else free
        entries.append(_entry(name, 2, right=right, start=first, size=len(content)))
    entries += [b"\0" * 68 + struct.pack("<III", free, free, free) + b"\0" * 48] * (-len(entries) % 4)
    table += [free] * (128 - len(table))
    header = bytes.fromhex("d0cf11e0a1b11ae1") + b"\0" * 16
    header += struct.pack("<HHHHH6xIIIIIIIIII", 0x3E, 3, 0xFFFE, 9, 6, 0, 1, 1, 0, 4096, end, 0, end, 0, 0)
    header += struct.pack("<108I", *[free] * 108)
    return header + struct.pack("<128I", *table) + b"".join(entries) + body


def _entry(
    name: str, kind: int, right: int = 0xFFFFFFFF, child: int = 0xFFFFFFFF, start: int = 0, size: int = 0
) -> bytes:
    encoded = name.encode("utf-16-le")
    none = 0xFFFFFFFF
    return (
        encoded.ljust(64, b"\0")
        + struct.pack("<HBBIII", len(encoded) + 2, kind, 1, none, right, child)
        + b"\0" * 36
        + struct.pack("<IQ", start, size)
    )


# --- pictures and recordings ----------------------------------------------------------------------------------------


def slide(number: int, size: tuple[int, int] = (1280, 720)) -> Image.Image:
    """A slide in the same template as all others: header, footer and logo are equal, the text differs."""
    random = np.random.default_rng(number)
    image = Image.new("RGB", (1280, 720), "white")
    draw = ImageDraw.Draw(image)
    draw.rectangle((0, 0, 1280, 90), fill=(0, 81, 158))
    draw.ellipse((1170, 15, 1230, 75), fill="white")
    draw.text((40, 680), "University of Example - Data Structures", fill="gray", font=ImageFont.load_default(20))
    title = " ".join(random.choice(_WORDS, 3))
    draw.text((40, 25), f"{number} {title}", fill="white", font=ImageFont.load_default(40))
    for line in range(8):
        text = " ".join(random.choice(_WORDS, random.integers(4, 8)))
        draw.text((80, 130 + 62 * line), text, fill="black", font=ImageFont.load_default(32))
    return image.resize(size) if size != image.size else image


def recorded(page: Image.Image, number: int) -> Image.Image:
    """The page as a recording shows it: smaller, moved, the speaker in front of a corner, recompressed."""
    frame = Image.new("RGB", (1280, 720), (30, 30, 30))
    frame.paste(page.resize((1040, 585)), (40 + 3 * (number % 5), 60))
    ImageDraw.Draw(frame).rectangle((1000, 480, 1280, 720), fill=(120, 90, 70))
    buffer = io.BytesIO()
    frame.save(buffer, "JPEG", quality=50)
    return Image.open(buffer).convert("RGB")


def picture(image: Image.Image, image_format: str, **options: object) -> bytes:
    out = io.BytesIO()
    image.save(out, image_format, **options)
    return out.getvalue()


def ffmpeg(*arguments: str, stdin: bytes = b"") -> bytes:
    command = ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", *arguments]
    return subprocess.run(command, input=stdin, capture_output=True, check=True).stdout


def sound(*parts: tuple[float, float]) -> bytes:
    """16 kHz mono samples: (seconds, amplitude from 0 to 1) one after the other."""
    pieces = [
        amplitude * np.sin(2 * np.pi * 300 * np.arange(int(seconds * 16000)) / 16000) for seconds, amplitude in parts
    ]
    return (np.concatenate(pieces) * 32767).astype("<i2").tobytes()
