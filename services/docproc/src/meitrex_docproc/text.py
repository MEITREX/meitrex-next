"""Cleaning of extracted text."""

import re
import unicodedata

_LIGATURES = str.maketrans(
    {"ﬀ": "ff", "ﬁ": "fi", "ﬂ": "fl", "ﬃ": "ffi", "ﬄ": "ffl", "ﬅ": "st", "ﬆ": "st", "\u00a0": " "}
)
#: PDFium reports a hyphen it recognised as the end of a line as U+0002 or U+FFFE.
_SPLIT_WORD = re.compile(r"[\x02\ufffe\u00ad]\n?")
#: NUL cannot be stored by Postgres, single surrogates not even be encoded; the others have no meaning in text.
_UNUSABLE = re.compile(r"[\x00-\x08\x0b-\x1f\x7f-\x9f\ud800-\udfff\ufdd0-\ufdef\uffff]")
_BLANK_LINES = re.compile(r"\n{3,}")


def clean(text: str) -> str:
    text = text.replace("\r\n", "\n").replace("\r", "\n").replace("\x0b", "\n")
    text = _SPLIT_WORD.sub(_join, text)
    text = _UNUSABLE.sub("", text).translate(_LIGATURES)
    text = "\n".join(line.rstrip() for line in text.split("\n"))
    return unicodedata.normalize("NFC", _BLANK_LINES.sub("\n\n", text)).strip()


def _join(split: re.Match[str]) -> str:
    """``Such-|baum`` was divided at the end of a line, ``Client-|Server`` is written that way."""
    return "-" if split.string[split.end() : split.end() + 1].isupper() else ""


def count_letters(text: str) -> int:
    return sum(character.isalpha() for character in text)
