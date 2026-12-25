"""``python -m meitrex_docproc`` starts the service."""

import ctypes
import logging
import sys

import structlog
import uvicorn

from meitrex_docproc.app import create_app
from meitrex_docproc.settings import Settings

_PR_SET_DUMPABLE = 4


def main() -> None:
    structlog.configure(
        processors=[
            structlog.processors.add_log_level,
            structlog.processors.TimeStamper(fmt="iso"),
            structlog.processors.format_exc_info,
            structlog.processors.JSONRenderer(),
        ],
        wrapper_class=structlog.make_filtering_bound_logger(logging.INFO),
    )
    if sys.platform == "linux":
        # Child processes run as the same user. Landlock keeps them away from /proc/<pid>/environ, and so does this for
        # the one process that has the token. In the image that is process 1; an init process would have it too.
        ctypes.CDLL(None).prctl(_PR_SET_DUMPABLE, 0, 0, 0, 0)
    settings = Settings()  # pyright: ignore[reportCallIssue] - filled from the environment
    uvicorn.run(
        create_app(settings),
        host=settings.host,
        port=settings.port,
        access_log=False,
        server_header=False,
        # Unfinished streams are cut off after this and repeated by core.
        timeout_graceful_shutdown=20,
    )


if __name__ == "__main__":
    main()
