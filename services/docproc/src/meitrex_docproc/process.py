# The way child processes are confined (own session, empty environment, kernel limits, whole group killed) follows
# `isolated` in python/plugin-sdk/src/mpa_plugin_sdk/helpers.py of MPA-Corpus,
# Copyright 2026 The MPA-Corpus contributors, Apache License 2.0 (licenses/mpa-corpus-tool). Changed: asyncio,
# output as a stream of lines, a launcher instead of preexec_fn that also ends what left the group, no network, no
# foreign files, more limits.
"""Child processes for everything that touches an untrusted file."""

import asyncio
import json
import os
import shutil
import signal
import sys
from collections.abc import AsyncGenerator, AsyncIterator, Mapping, Sequence
from contextlib import asynccontextmanager
from dataclasses import dataclass
from pathlib import Path

import structlog
from pydantic import TypeAdapter, ValidationError

from meitrex_docproc._launch import Plan
from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.models import MIB, Failure, Finished, WorkerLine

log = structlog.get_logger()

_LAUNCHER = str(Path(__file__).with_name("_launch.py"))
_LINE_LIMIT = 64 * MIB
_STDERR_KEPT = 4000
_WORKER_LINE: TypeAdapter[WorkerLine] = TypeAdapter(WorkerLine)
#: Signals a parser dies of when a file breaks it. The same file would do it again.
_CRASHES = {signal.SIGSEGV, signal.SIGABRT, signal.SIGBUS, signal.SIGFPE, signal.SIGILL, signal.SIGTRAP}
#: Address space is reserved, not used, and LibreOffice reserves a lot: 4 GiB made conversions fail for MPA-Corpus.
_ADDRESS_SPACE = 16 * 1024 * MIB
_THREADS = 4
#: Processes and threads. The kernel counts all of the user, so this must leave room for the other requests, also of
#: other instances on the same machine. It is there to stop a flood.
_PROCESSES = 1024

#: What Python, LibreOffice and ffmpeg read. Nothing here differs between installations, and nothing is secret.
_READABLE = [
    "/usr", "/lib", "/lib64", "/bin",
    "/etc/fonts", "/etc/ld.so.cache", "/etc/libreoffice", "/etc/localtime",
    "/var/cache/fontconfig", "/var/lib/libreoffice", "/var/spool/libreoffice",
    "/dev/null", "/dev/urandom",
    "/sys/devices/system/cpu",
    # this package and its libraries
    sys.prefix, sys.base_prefix, str(Path(__file__).parents[1]),
]  # fmt: skip

#: LibreOffice creates a socket here if the directory is writable, and does not start if it cannot. The name comes from
#: the random directory of the request, so another request cannot find it.
_SOCKETS = ["/tmp", "/var/tmp"]  # noqa: S108


@dataclass(frozen=True)
class Limits:
    memory_mb: int
    output_mb: int
    cpu_seconds: float
    landlock_required: bool = True

    def plan(self, writable: Sequence[Path], readable: Sequence[Path]) -> Plan:
        # Per process, over all its threads. At the soft limit comes SIGXCPU, at the hard one SIGKILL.
        cpu = int(self.cpu_seconds * _THREADS) + 1
        both = {
            "AS": _ADDRESS_SPACE,
            "DATA": self.memory_mb * MIB,
            "FSIZE": self.output_mb * MIB,
            "NOFILE": 1024,
            "NPROC": _PROCESSES,
            "CORE": 0,
        }
        return {
            "limits": {"CPU": (cpu, cpu + 5), **{name: (value, value) for name, value in both.items()}},
            "read": [*_READABLE, *map(str, readable)],
            "write": ["/dev/null", *map(str, writable)],
            "sockets": _SOCKETS if writable else [],
            "landlock_required": self.landlock_required,
        }


@dataclass(frozen=True)
class Ran:
    returncode: int
    stdout: str
    stderr: str


def _environment(home: Path) -> dict[str, str]:
    return {
        "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
        "HOME": str(home),
        "TMPDIR": str(home),
        "LANG": "C.UTF-8",
        "MALLOC_ARENA_MAX": "2",
        "OPENBLAS_NUM_THREADS": "1",
    }


async def _tail(stream: asyncio.StreamReader) -> str:
    kept = b""
    while chunk := await stream.read(65536):
        kept = (kept + chunk)[-_STDERR_KEPT:]
    return kept.decode("utf-8", "replace")


@asynccontextmanager
async def _confined(
    argv: Sequence[str], home: Path, limits: Limits, writes: bool
) -> AsyncGenerator[tuple[asyncio.subprocess.Process, asyncio.StreamReader, asyncio.Task[str]]]:
    plan = limits.plan([home], []) if writes else limits.plan([], [home])
    # The standard input stays with the launcher: closing it ends the program and all it has started.
    process = await asyncio.create_subprocess_exec(
        sys.executable, "-I", "-S", "-B", _LAUNCHER, json.dumps(plan), *argv,
        cwd=home, env=_environment(home), limit=_LINE_LIMIT, start_new_session=True,
        stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE,
    )  # fmt: skip
    assert process.stdin is not None  # noqa: S101
    assert process.stdout is not None  # noqa: S101
    assert process.stderr is not None  # noqa: S101
    stderr = asyncio.create_task(_tail(process.stderr))
    try:
        yield process, process.stdout, stderr
    finally:
        process.stdin.close()
        # Reading to the end closes the pipes; with all processes dead that is only what they still hold.
        _, late = await asyncio.wait(
            [asyncio.create_task(_tail(process.stdout)), stderr, asyncio.create_task(process.wait())],
            timeout=10,
        )
        if late:
            # The launcher goes on trying, for example while the kernel waits for a disk.
            log.error("child_does_not_end", launcher=process.pid)


async def run_tool(argv: Sequence[str], home: Path, limits: Limits) -> Ran:
    """Run a program to its end, which may write to ``home``. When the caller is cancelled the program is killed."""
    async with _confined(argv, home, limits, writes=True) as (process, stdout, stderr):
        out = await _tail(stdout)
        return Ran(await process.wait(), out, await stderr)


async def run_worker(
    name: str, parameters: Mapping[str, object], home: Path, limits: Limits
) -> AsyncIterator[WorkerLine]:
    """Run a module of ``meitrex_docproc.workers`` and yield its lines, ``Finished`` last.

    Every line is parsed: a worker that a file has taken over can send wrong content, but nothing else. It cannot
    write any file.
    """
    parameter_file = home / f"{name}.json"
    # "x" does not follow a link that a program before has left there.
    with parameter_file.open("x", encoding="utf-8") as file:
        json.dump(parameters, file)
    argv = [sys.executable, "-I", "-B", "-m", "meitrex_docproc.workers", name, str(parameter_file)]
    async with _confined(argv, home, limits, writes=False) as (process, stdout, stderr):
        while raw := await _read_line(stdout):
            try:
                line = _WORKER_LINE.validate_json(raw)
            except ValidationError as exc:
                raise DocprocError(ErrorCode.INTERNAL, f"The {name} worker sent an unreadable line.") from exc
            if isinstance(line, Failure):
                if line.detail:
                    log.warning("worker_failed", worker=name, detail=line.detail)
                raise DocprocError(line.code, line.message)
            yield line
            if isinstance(line, Finished):
                return
        raise _died(name, await process.wait(), await stderr)


async def _read_line(stdout: asyncio.StreamReader) -> bytes:
    try:
        return await stdout.readline()
    except ValueError as exc:
        raise DocprocError(ErrorCode.INTERNAL, "A worker sent a line that is too long.") from exc


def _died(name: str, returncode: int, stderr: str) -> DocprocError:
    log.warning("worker_died", worker=name, returncode=returncode, stderr=stderr[-1000:])
    if -returncode in _CRASHES:
        return DocprocError(ErrorCode.CORRUPT, "The file made its reader crash.")
    if -returncode == signal.SIGXCPU:
        return DocprocError(ErrorCode.TIMEOUT, "Processing took too much CPU time.")
    return DocprocError(ErrorCode.INTERNAL, f"The {name} worker ended unexpectedly.")


def find_program(name: str) -> str | None:
    return shutil.which(name)
