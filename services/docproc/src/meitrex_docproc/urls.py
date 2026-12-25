"""Which URLs the worker may talk to.

A plain ``startswith`` on the text would accept ``http://rustfs:9000@evil/`` or ``http://rustfs:9000.evil/`` for the
prefix ``http://rustfs:9000``. So both sides are parsed, with the parser that also opens the connection, and compared
part by part.
"""

import re
from dataclasses import dataclass
from typing import Self

import httpx

from meitrex_docproc.errors import DocprocError, ErrorCode

_FORBIDDEN = re.compile(r"[\s\\\x00-\x1f\x7f]")
_DOT_SEGMENT = re.compile(r"(^|/)(\.|%2e){1,2}(/|%2f|$)", re.IGNORECASE)
_DEFAULT_PORTS = {"http": 80, "https": 443}


def _origin(url: httpx.URL) -> tuple[str, str, int]:
    return url.scheme, url.host.lower(), url.port or _DEFAULT_PORTS[url.scheme]


def _parse(text: str) -> httpx.URL:
    if _FORBIDDEN.search(text):
        raise ValueError("contains characters that do not belong in a URL")
    try:
        url = httpx.URL(text)
    except httpx.InvalidURL as exc:
        raise ValueError("is not a URL") from exc
    if url.scheme not in _DEFAULT_PORTS or not url.host:
        raise ValueError("is not an absolute http or https URL")
    if url.userinfo or url.fragment:
        raise ValueError("must not contain credentials or a fragment")
    return url


@dataclass(frozen=True)
class UrlPrefix:
    scheme: str
    host: str
    port: int
    path: str

    @classmethod
    def parse(cls, text: str) -> Self:
        try:
            url = _parse(text)
        except ValueError as exc:
            raise ValueError(f"allowed URL {text!r} {exc}") from exc
        if url.query:
            raise ValueError(f"allowed URL {text!r} must not have a query")
        return cls(*_origin(url), url.raw_path.decode("ascii"))

    def covers(self, url: httpx.URL) -> bool:
        if _origin(url) != (self.scheme, self.host, self.port):
            return False
        path = url.raw_path.decode("ascii").partition("?")[0]
        base = self.path.rstrip("/")
        return path == base or path.startswith(base + "/")


def check_url(text: str, allowed: tuple[UrlPrefix, ...]) -> httpx.URL:
    """The parsed URL, or ``URL_NOT_ALLOWED``. The message never repeats the URL: it carries a signature."""
    try:
        url = _parse(text)
    except ValueError as exc:
        raise DocprocError(ErrorCode.URL_NOT_ALLOWED, f"The URL {exc}.") from exc
    path = url.raw_path.decode("ascii").partition("?")[0]
    if _DOT_SEGMENT.search(path) or not any(prefix.covers(url) for prefix in allowed):
        raise DocprocError(ErrorCode.URL_NOT_ALLOWED, "The URL is not on the configured object storage.")
    return url
