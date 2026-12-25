"""Decides what a document is, from its content alone."""

import struct
import zipfile
from collections.abc import Mapping
from pathlib import Path
from typing import Any, NamedTuple

import olefile
import pptx

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.models import MIB, Inspected
from meitrex_docproc.text import clean
from meitrex_docproc.workers.output import Output

#: What an Office file may hold when unpacked. More is a mistake or an attack.
_MAX_UNPACKED = 2048 * MIB
_MAX_TITLE = 300

_IMAGES = (
    (b"\x89PNG\r\n\x1a\n", 0),
    (b"\xff\xd8\xff", 0),
    (b"GIF87a", 0),
    (b"GIF89a", 0),
    (b"BM", 0),
    (b"II*\x00", 0),
    (b"MM\x00*", 0),
    (b"WEBP", 8),
)


class _Office(NamedTuple):
    extension: str
    import_filter: str
    export_filter: str


# Naming the filter keeps LibreOffice from guessing: a file is read as what it was recognised as, or not at all.
_OOXML = {
    "word/": _Office("docx", "MS Word 2007 XML", "writer_pdf_Export"),
    "ppt/": _Office("pptx", "Impress MS PowerPoint 2007 XML", "impress_pdf_Export"),
    "xl/": _Office("xlsx", "Calc MS Excel 2007 XML", "calc_pdf_Export"),
}
_OPEN_DOCUMENT = {
    "application/vnd.oasis.opendocument.text": _Office("odt", "writer8", "writer_pdf_Export"),
    "application/vnd.oasis.opendocument.presentation": _Office("odp", "impress8", "impress_pdf_Export"),
    "application/vnd.oasis.opendocument.spreadsheet": _Office("ods", "calc8", "calc_pdf_Export"),
}
_BINARY = {
    "worddocument": _Office("doc", "MS Word 97", "writer_pdf_Export"),
    "powerpoint document": _Office("ppt", "MS PowerPoint 97", "impress_pdf_Export"),
    "workbook": _Office("xls", "MS Excel 97", "calc_pdf_Export"),
    "book": _Office("xls", "MS Excel 95", "calc_pdf_Export"),
}
_RTF = _Office("rtf", "Rich Text Format", "writer_pdf_Export")


def run(parameters: Mapping[str, Any], output: Output) -> list[str]:
    output.send(inspect(Path(parameters["source"])))
    return []


def inspect(source: Path) -> Inspected:
    with source.open("rb") as file:
        head = file.read(1024)
    # Readers accept some bytes in front of the PDF header, and such files exist.
    if b"%PDF-" in head:
        return Inspected(kind="PDF")
    if any(head[at : at + len(magic)] == magic for magic, at in _IMAGES):
        return Inspected(kind="IMAGE")
    if head.startswith(b"{\\rtf"):
        return _office(_RTF)
    if head.startswith(b"PK\x03\x04"):
        return _inspect_zip(source)
    if head.startswith(olefile.MAGIC):
        return _inspect_compound(source)
    raise _unsupported()


def _office(office: _Office, titles: list[str | None] | None = None, warnings: list[str] | None = None) -> Inspected:
    return Inspected(kind="OFFICE", **office._asdict(), titles=titles, warnings=warnings or [])


def _unsupported() -> DocprocError:
    return DocprocError(ErrorCode.UNSUPPORTED_TYPE, "The file is neither a PDF nor an Office document nor a picture.")


def _encrypted() -> DocprocError:
    return DocprocError(ErrorCode.ENCRYPTED, "The document needs a password.")


# --- OOXML and OpenDocument -----------------------------------------------------------------------------------------


def _inspect_zip(source: Path) -> Inspected:
    try:
        with zipfile.ZipFile(source) as archive:
            entries = archive.infolist()
            if sum(entry.file_size for entry in entries) > _MAX_UNPACKED:
                raise DocprocError(ErrorCode.TOO_LARGE, "The document is too large when unpacked.")
            names = {entry.filename for entry in entries}
            if "[Content_Types].xml" in names:
                for folder, office in _OOXML.items():
                    if any(name.startswith(folder) for name in names):
                        titles, warnings = _slides(source) if folder == "ppt/" else (None, [])
                        return _office(office, titles, warnings)
            if "mimetype" in names:
                with archive.open("mimetype") as file:
                    media_type = file.read(200).decode("ascii", "replace").strip()
                office = _OPEN_DOCUMENT.get(media_type.removesuffix("-template"))
                if office:
                    if "META-INF/manifest.xml" in names:
                        with archive.open("META-INF/manifest.xml") as file:
                            if b"encryption-data" in file.read(16 * MIB):
                                raise _encrypted()
                    return _office(office)
    except (zipfile.BadZipFile, NotImplementedError, EOFError, RuntimeError, OSError) as exc:
        raise DocprocError(ErrorCode.CORRUPT, "The document is damaged.") from exc
    raise _unsupported()


def _slides(source: Path) -> tuple[list[str | None] | None, list[str]]:
    """Titles of the slides that end up in the PDF, and what is left out of it."""
    titles: list[str | None] = []
    notes = hidden = False
    try:
        for slide in pptx.Presentation(str(source)).slides:
            if slide.has_notes_slide:
                frame = slide.notes_slide.notes_text_frame
                notes = notes or (frame is not None and bool(frame.text.strip()))
            if slide.element.get("show") in ("0", "false"):
                hidden = True
                continue
            title = slide.shapes.title
            text = " ".join(clean(title.text_frame.text).split()) if title is not None else ""
            titles.append(text[:_MAX_TITLE] or None)
    except MemoryError:
        raise
    except Exception:
        return None, ["TITLES_UNREADABLE"]
    warnings = ["NOTES_IGNORED"] if notes else []
    return titles, [*warnings, "HIDDEN_SLIDES_IGNORED"] if hidden else warnings


# --- Office 97-2003 -------------------------------------------------------------------------------------------------


def _inspect_compound(source: Path) -> Inspected:
    try:
        with olefile.OleFileIO(str(source)) as compound:
            streams = {path[0].lower(): path[0] for path in compound.listdir() if len(path) == 1}
            # OOXML with a password is a compound file around the encrypted package.
            if "encryptedpackage" in streams:
                raise _encrypted()
            for name, office in _BINARY.items():
                if name in streams:
                    if _binary_is_encrypted(compound, streams, name):
                        raise _encrypted()
                    return _office(office)
    except (OSError, ValueError, IndexError, struct.error) as exc:
        raise DocprocError(ErrorCode.CORRUPT, "The document is damaged.") from exc
    raise _unsupported()


def _binary_is_encrypted(compound: Any, streams: dict[str, str], name: str) -> bool:
    head: bytes = compound.openstream(streams[name]).read(4096)
    if name == "worddocument":
        # FibBase.fEncrypted, [MS-DOC] 2.5.2
        return len(head) > 11 and bool(head[11] & 0x01)
    if name == "powerpoint document":
        # CurrentUserAtom.headerToken, [MS-PPT] 2.3.2
        user = compound.openstream(streams["current user"]).read(16) if "current user" in streams else b""
        return user[12:16] == b"\xdf\xc4\xd1\xf3"
    # A FilePass record near the beginning, [MS-XLS] 2.4.117
    at = 0
    while at + 4 <= len(head):
        kind, length = struct.unpack_from("<HH", head, at)
        if kind == 0x002F:
            return True
        at += 4 + length
    return False
