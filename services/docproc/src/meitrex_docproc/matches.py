"""``/v1/matches``."""

import base64
import binascii
import time
from collections.abc import AsyncGenerator, Iterable

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.features import FeaturesInvalidError, FeaturesOutdatedError, check
from meitrex_docproc.models import Finished, Line, Match, MatchDone, MatchItem, MatchRequest
from meitrex_docproc.process import run_worker
from meitrex_docproc.work import Work


def check_features(items: Iterable[MatchItem]) -> None:
    """Version and size of all features, cheap enough to do before the answer starts."""
    try:
        for item in items:
            check(base64.b64decode(item.features, validate=True))
    except FeaturesOutdatedError as exc:
        raise DocprocError(
            ErrorCode.FEATURES_OUTDATED, "The features were made by another version. Process the files again."
        ) from exc
    except (FeaturesInvalidError, binascii.Error, ValueError) as exc:
        raise DocprocError(ErrorCode.INVALID_REQUEST, "The features are damaged.") from exc


async def process_matches(work: Work, request: MatchRequest) -> AsyncGenerator[Line]:
    started = time.monotonic()
    found = 0
    with work.directory() as home:
        # Comparing needs no file, but the input may be large and the work is pure CPU time, so it runs outside too.
        limits = work.limits(work.settings.media_timeout_seconds)
        async for line in run_worker("match", request.model_dump(mode="json"), home, limits):
            match line:
                case Match():
                    found += 1
                    yield line
                case Finished():
                    pass
                case _:
                    raise DocprocError(ErrorCode.INTERNAL, "The match worker sent an unexpected line.")
    yield MatchDone(matches=found, seconds=round(time.monotonic() - started, 1), warnings=[])
