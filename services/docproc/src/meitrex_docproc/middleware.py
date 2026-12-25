"""Token and body size, checked before FastAPI reads a body."""

import hmac

from starlette.datastructures import Headers
from starlette.responses import Response
from starlette.types import ASGIApp, Message, Receive, Scope, Send

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.models import MIB, ErrorLine

#: Features are about 48 KB per picture in base64; this is room for 5,000 pictures.
_MATCH_BODY = 256 * MIB
_OTHER_BODY = MIB


def error_response(error: DocprocError) -> Response:
    headers: dict[str, str] = {}
    if error.code is ErrorCode.UNAUTHORIZED:
        headers["WWW-Authenticate"] = "Bearer"
    if error.code is ErrorCode.BUSY:
        headers["Retry-After"] = "15"
    return Response(
        ErrorLine.of(error).model_dump_json(by_alias=True),
        status_code=error.code.status,
        media_type="application/json",
        headers=headers,
    )


class GuardMiddleware:
    def __init__(self, app: ASGIApp, token: str) -> None:
        self._app = app
        self._token = token.encode()

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        # Everything but the three open paths needs the token, so a new route is protected without further work.
        if scope["type"] != "http" or scope["path"] in ("/healthz", "/readyz", "/metrics"):
            await self._app(scope, receive, send)
            return
        headers = Headers(scope=scope)
        if not self._authorized(headers.get("authorization", "")):
            error = DocprocError(ErrorCode.UNAUTHORIZED, "The bearer token is missing or wrong.")
            await error_response(error)(scope, receive, send)
            return

        limit = _MATCH_BODY if scope["path"] == "/v1/matches" else _OTHER_BODY
        too_large = DocprocError(ErrorCode.TOO_LARGE, f"The request body is larger than {limit} bytes.")
        declared = headers.get("content-length", "")
        if declared.isdigit() and int(declared) > limit:
            await error_response(too_large)(scope, receive, send)
            return
        body = bytearray()
        more = True
        while more:
            message = await receive()
            if message["type"] == "http.disconnect":
                return
            body += message.get("body", b"")
            more = message.get("more_body", False)
            if len(body) > limit:
                await error_response(too_large)(scope, receive, send)
                return
        whole: Message | None = {"type": "http.request", "body": bytes(body), "more_body": False}
        del body

        async def replayed() -> Message:
            nonlocal whole
            message, whole = whole, None
            return message or await receive()

        await self._app(scope, replayed, send)

    def _authorized(self, header: str) -> bool:
        scheme, _, token = header.partition(" ")
        same = hmac.compare_digest(token.strip().encode("utf-8", "surrogateescape"), self._token)
        return same and scheme.lower() == "bearer"
