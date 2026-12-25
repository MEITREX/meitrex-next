"""The error codes of the contract (section 9.5)."""

from enum import StrEnum


class ErrorCode(StrEnum):
    INVALID_REQUEST = "INVALID_REQUEST"
    UNAUTHORIZED = "UNAUTHORIZED"
    URL_NOT_ALLOWED = "URL_NOT_ALLOWED"
    TOO_LARGE = "TOO_LARGE"
    UNSUPPORTED_TYPE = "UNSUPPORTED_TYPE"
    ENCRYPTED = "ENCRYPTED"
    CORRUPT = "CORRUPT"
    CONVERSION_FAILED = "CONVERSION_FAILED"
    FEATURES_OUTDATED = "FEATURES_OUTDATED"
    BUSY = "BUSY"
    SOURCE_UNAVAILABLE = "SOURCE_UNAVAILABLE"
    OUTPUT_UNAVAILABLE = "OUTPUT_UNAVAILABLE"
    TIMEOUT = "TIMEOUT"
    INTERNAL = "INTERNAL"

    @property
    def status(self) -> int:
        return _STATUS[self]

    @property
    def retryable(self) -> bool:
        """Whether the same file may work next time. What took too long once takes too long again."""
        return self.status >= 500 and self is not ErrorCode.TIMEOUT


_STATUS = {
    ErrorCode.INVALID_REQUEST: 400,
    ErrorCode.UNAUTHORIZED: 401,
    ErrorCode.URL_NOT_ALLOWED: 403,
    ErrorCode.TOO_LARGE: 413,
    ErrorCode.UNSUPPORTED_TYPE: 415,
    ErrorCode.ENCRYPTED: 422,
    ErrorCode.CORRUPT: 422,
    ErrorCode.CONVERSION_FAILED: 422,
    ErrorCode.FEATURES_OUTDATED: 422,
    ErrorCode.INTERNAL: 500,
    ErrorCode.SOURCE_UNAVAILABLE: 502,
    ErrorCode.OUTPUT_UNAVAILABLE: 502,
    ErrorCode.BUSY: 503,
    ErrorCode.TIMEOUT: 504,
}


class DocprocError(Exception):
    """An error for the caller. The message must not contain URLs, tokens or document text."""

    def __init__(self, code: ErrorCode, message: str) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
