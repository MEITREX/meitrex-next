"""How much memory a request may use, derived from what the container has."""

import os
from pathlib import Path

import structlog

from meitrex_docproc.models import MIB

log = structlog.get_logger()

#: cgroup v2 and v1, as a container sees its own limit.
_CGROUP_FILES = (Path("/sys/fs/cgroup/memory.max"), Path("/sys/fs/cgroup/memory/memory.limit_in_bytes"))
#: The service itself, including the body of a large request for matches.
_SERVICE_MB = 768
#: More does not help: a document that needs more is broken or made to need it.
_MOST_MB = 3072
#: LibreOffice needs this for a normal document.
_LEAST_MB = 512


def container_mb() -> int:
    """The limit of the container, or the memory of the machine where that is less."""
    found = [os.sysconf("SC_PHYS_PAGES") * os.sysconf("SC_PAGE_SIZE")]
    for file in _CGROUP_FILES:
        try:
            text = file.read_text(encoding="ascii").strip()
        except OSError:
            continue
        if text.isdigit():
            found.append(int(text))
    return min(found) // MIB


def request_mb(container: int, requests: int) -> int:
    share = (container - _SERVICE_MB) // requests
    if share < _LEAST_MB:
        log.warning("little_memory", container_mb=container, needed_mb=_SERVICE_MB + requests * _LEAST_MB)
    return max(_LEAST_MB, min(share, _MOST_MB))
