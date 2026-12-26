"""Starts a confined program, waits for it, and ends everything it has started.

Called as ``python -I -S _launch.py <plan as JSON> <program> <arguments>``; standard library only. A separate program
instead of ``preexec_fn``, which is not safe in a process with threads.

This process stays the parent of the program. Descendants that lose their parent (double fork, ``setsid``) become its
children, so it can find them all. It ends them when the program ends, or as soon as its standard input is closed:
that is how the service says that it is no longer interested, and what happens when the service dies.

What holds for the program and everything it starts:

* limits from the kernel for address space, private memory, CPU time, processes, file size and open files, no core dumps
* no new privileges
* files (Landlock): it reads the programs and libraries it needs and changes nothing but the paths in ``write`` and
  sockets in ``sockets``. Other
  requests and ``/proc`` are out of reach.
* system calls (seccomp): no sockets except Unix ones, no io_uring (which could open sockets too), no memory of other
  processes, no signals, limits or priorities for them, no shared memory or semaphores that outlive it

Landlock and seccomp need no privileges, unlike namespaces, so this also works in a container without any.
"""

import contextlib
import ctypes
import json
import os
import platform
import resource
import select
import signal
import struct
import sys
import time
import traceback
from pathlib import Path
from types import FrameType
from typing import NoReturn, TypedDict

_PR_SET_PDEATHSIG = 1
_PR_SET_DUMPABLE = 4
_PR_SET_SECCOMP = 22
_PR_SET_CHILD_SUBREAPER = 36
_PR_SET_NO_NEW_PRIVS = 38
_SECCOMP_MODE_FILTER = 2

_ALLOW = 0x7FFF0000
_KILL_PROCESS = 0x80000000
_EACCES = 0x00050000 | 13

_AF_UNIX = 1

# machine -> audit architecture and system call numbers
_ARCHITECTURES = {"x86_64": 0xC000003E, "aarch64": 0xC00000B7}
_CALLS = {
    "socket": {"x86_64": 41, "aarch64": 198},
    "prlimit64": {"x86_64": 302, "aarch64": 261},
    "fcntl": {"x86_64": 72, "aarch64": 25},
    "ioctl": {"x86_64": 16, "aarch64": 29},
}
#: ptrace, process_vm_readv, process_vm_writev, pidfd_getfd, io_uring_setup,
#: kill, tkill, tgkill, rt_sigqueueinfo, rt_tgsigqueueinfo, pidfd_send_signal, shmget, msgget, mq_open, semget,
#: setpriority, sched_setparam, sched_setscheduler, sched_setattr, sched_setaffinity, ioprio_set
_REFUSED = {
    "x86_64": (101, 310, 311, 438, 425, 62, 200, 234, 129, 297, 424, 29, 68, 240, 64, 141, 142, 144, 314, 203, 251),
    "aarch64": (117, 270, 271, 438, 425, 129, 130, 131, 138, 240, 424, 194, 186, 180, 190, 140, 118, 119, 274, 122, 30),
}
#: F_SETOWN, F_SETSIG, F_SETOWN_EX; FIOSETOWN, SIOCSPGRP: other ways to have a signal sent to any process.
_REFUSED_FCNTL = (8, 10, 15)
_REFUSED_IOCTL = (0x8901, 0x8902)
_X32_BIT = 0x40000000

# Landlock has the same numbers on all machines.
_LANDLOCK_CREATE_RULESET, _LANDLOCK_ADD_RULE, _LANDLOCK_RESTRICT_SELF = 444, 445, 446
_FS_EXECUTE, _FS_WRITE_FILE, _FS_READ_FILE, _FS_READ_DIR = 1 << 0, 1 << 1, 1 << 2, 1 << 3
_FS_REMOVE_DIR, _FS_REMOVE_FILE, _FS_MAKE_DIR, _FS_MAKE_REG, _FS_MAKE_SOCK = 1 << 4, 1 << 5, 1 << 7, 1 << 8, 1 << 9
_FS_REFER, _FS_TRUNCATE, _FS_IOCTL_DEV = 1 << 13, 1 << 14, 1 << 15
_FS_FIRST_VERSION = (1 << 13) - 1
#: What can be allowed for a path that is not a directory.
_FS_OF_FILES = _FS_EXECUTE | _FS_WRITE_FILE | _FS_READ_FILE | _FS_TRUNCATE | _FS_IOCTL_DEV
_READ = _FS_EXECUTE | _FS_READ_FILE | _FS_READ_DIR
#: Not in it: links, pipes and devices, with which it could lead the service somewhere else, and execution.
_WRITE = (
    _FS_READ_FILE | _FS_READ_DIR | _FS_WRITE_FILE | _FS_TRUNCATE | _FS_REFER
    | _FS_REMOVE_DIR | _FS_REMOVE_FILE | _FS_MAKE_DIR | _FS_MAKE_REG | _FS_MAKE_SOCK
)  # fmt: skip
_SOCKETS = _FS_MAKE_SOCK | _FS_REMOVE_FILE


class Plan(TypedDict):
    #: Names without RLIMIT_, with the soft and the hard limit.
    limits: dict[str, tuple[int, int]]
    #: Paths; what does not exist is left out.
    read: list[str]
    write: list[str]
    #: Directories in which it may only create and remove Unix sockets.
    sockets: list[str]
    landlock_required: bool


# --- system calls ---------------------------------------------------------------------------------------------------


def _filter(machine: str) -> bytes:
    """A classic BPF program over ``struct seccomp_data``: nr at 0, arch at 4, arguments of 8 bytes from 16."""
    load, jump_equal, jump_greater_equal, ret = 0x20, 0x15, 0x35, 0x06
    program = [
        (load, 0, 0, 4),
        (jump_equal, 1, 0, _ARCHITECTURES[machine]),
        (ret, 0, 0, _KILL_PROCESS),
        (load, 0, 0, 0),
        (jump_greater_equal, 0, 1, _X32_BIT),
        (ret, 0, 0, _KILL_PROCESS),
    ]
    for call in _REFUSED[machine]:
        program += [(jump_equal, 0, 1, call), (ret, 0, 0, _EACCES)]
    # Only with this first argument; for prlimit64 it is the process, and 0 the caller itself.
    for name, wanted in (("socket", _AF_UNIX), ("prlimit64", 0)):
        program += [
            (jump_equal, 0, 4, _CALLS[name][machine]),
            (load, 0, 0, 16),
            (jump_equal, 0, 1, wanted),
            (ret, 0, 0, _ALLOW),
            (ret, 0, 0, _EACCES),
        ]
    # Not with these second arguments.
    for name, unwanted in (("fcntl", _REFUSED_FCNTL), ("ioctl", _REFUSED_IOCTL)):
        program += [(jump_equal, 0, 2 + 2 * len(unwanted), _CALLS[name][machine]), (load, 0, 0, 24)]
        for value in unwanted:
            program += [(jump_equal, 0, 1, value), (ret, 0, 0, _EACCES)]
        program += [(ret, 0, 0, _ALLOW)]
    program += [(ret, 0, 0, _ALLOW)]
    return b"".join(struct.pack("=HBBI", *instruction) for instruction in program)


class _Program(ctypes.Structure):
    _fields_ = (("length", ctypes.c_ushort), ("filter", ctypes.c_char_p))


def _libc() -> ctypes.CDLL:
    libc = ctypes.CDLL(None, use_errno=True)
    libc.syscall.restype = ctypes.c_long
    return libc


def _prctl(libc: ctypes.CDLL, option: int, *arguments: object) -> None:
    padded = [*arguments, *[ctypes.c_ulong(0)] * (4 - len(arguments))]
    if libc.prctl(ctypes.c_int(option), *padded) != 0:
        raise OSError(ctypes.get_errno(), f"prctl({option})")


# --- files ----------------------------------------------------------------------------------------------------------


def landlock_version() -> int:
    """0 if the kernel does not have it, has it switched off, or the container runtime does not let it through."""
    version = _libc().syscall(ctypes.c_long(_LANDLOCK_CREATE_RULESET), None, ctypes.c_size_t(0), ctypes.c_uint(1))
    return max(0, version)


def _landlock(libc: ctypes.CDLL, version: int, plan: Plan) -> None:
    def call(number: int, *arguments: object) -> int:
        result = libc.syscall(ctypes.c_long(number), *arguments)
        if result < 0:
            raise OSError(ctypes.get_errno(), f"landlock ({number})")
        return result

    handled = _FS_FIRST_VERSION
    for since, right in ((2, _FS_REFER), (3, _FS_TRUNCATE), (5, _FS_IOCTL_DEV)):
        handled |= right if version >= since else 0
    # Abstract Unix sockets and signals of processes outside.
    scoped = 3 if version >= 6 else 0
    rules = struct.pack("=QQQ", handled, 0, scoped)
    ruleset = call(_LANDLOCK_CREATE_RULESET, rules, ctypes.c_size_t(len(rules)), ctypes.c_uint(0))
    for paths, rights in ((plan["read"], _READ), (plan["write"], _WRITE), (plan["sockets"], _SOCKETS)):
        for path in paths:
            try:
                file = os.open(path, os.O_PATH | os.O_CLOEXEC)
            except FileNotFoundError:
                continue
            allowed = rights & handled & (-1 if Path(path).is_dir() else _FS_OF_FILES)
            rule = struct.pack("=Qi", allowed, file)
            call(_LANDLOCK_ADD_RULE, ctypes.c_int(ruleset), ctypes.c_int(1), rule, ctypes.c_uint(0))
            os.close(file)
    call(_LANDLOCK_RESTRICT_SELF, ctypes.c_int(ruleset), ctypes.c_uint(0))
    os.close(ruleset)


# --- the program ----------------------------------------------------------------------------------------------------


def _become(plan: Plan, command: list[str], parent: int) -> NoReturn:
    libc = _libc()
    # If memory runs out all the same, the kernel should take this process and not the service.
    Path("/proc/self/oom_score_adj").write_text("1000", encoding="ascii")
    null = os.open(os.devnull, os.O_RDONLY)
    os.dup2(null, 0)
    for name, wanted in plan["limits"].items():
        which = getattr(resource, f"RLIMIT_{name}")
        _, hard = resource.getrlimit(which)
        soft_limit, hard_limit = (value if hard == resource.RLIM_INFINITY else min(value, hard) for value in wanted)
        resource.setrlimit(which, (soft_limit, hard_limit))
    _prctl(libc, _PR_SET_PDEATHSIG, ctypes.c_ulong(signal.SIGKILL))
    if os.getppid() != parent:
        raise SystemExit("The parent is gone.")
    _prctl(libc, _PR_SET_NO_NEW_PRIVS, ctypes.c_ulong(1))
    version = landlock_version()
    if version:
        _landlock(libc, version, plan)
    elif plan["landlock_required"]:
        raise SystemExit("The kernel does not offer Landlock.")
    code = _filter(platform.machine())
    program = _Program(len(code) // 8, code)
    _prctl(libc, _PR_SET_SECCOMP, ctypes.c_ulong(_SECCOMP_MODE_FILTER), ctypes.byref(program))
    # Python ignores these; an ignored signal would stay ignored in the program.
    for number in (signal.SIGPIPE, signal.SIGXFSZ):
        signal.signal(number, signal.SIG_DFL)
    os.execve(command[0], command, os.environ)  # noqa: S606


# --- its parent -----------------------------------------------------------------------------------------------------


def _descendants() -> set[int]:
    children: dict[int, list[int]] = {}
    for entry in os.listdir("/proc"):  # noqa: PTH208
        if entry.isdigit():
            try:
                stat = Path(f"/proc/{entry}/stat").read_bytes()
            except (FileNotFoundError, ProcessLookupError):
                continue
            # The name in brackets is chosen by the process and may contain anything.
            parent = int(stat[stat.rindex(b")") + 1 :].split()[1])
            children.setdefault(parent, []).append(int(entry))
    found: set[int] = set()
    waiting = [os.getpid()]
    while waiting:
        new = children.get(waiting.pop(), [])
        found.update(new)
        waiting += new
    return found


def _signal(processes: set[int], number: int) -> None:
    for process in processes:
        with contextlib.suppress(ProcessLookupError):
            os.kill(process, number)


def _end_descendants() -> None:
    """Stops them all first: a stopped process starts no new one, and it still counts for the limit of processes."""
    while True:
        stopped: set[int] = set()
        while new := _descendants() - stopped:
            _signal(new, signal.SIGSTOP)
            stopped |= new
        _signal(stopped, signal.SIGKILL)
        try:
            while os.waitpid(-1, os.WNOHANG)[0]:
                pass
        except ChildProcessError:
            # Whoever loses its parent becomes a child of this process, so without children there are no descendants.
            return
        time.sleep(0.002)


def _wake_up(number: int, frame: FrameType | None) -> None:
    """Does nothing, but only a signal with a handler writes to the wake-up pipe."""


def _supervise(plan: Plan, command: list[str]) -> int:
    libc = _libc()
    _prctl(libc, _PR_SET_CHILD_SUBREAPER, ctypes.c_ulong(1))
    child_ended, wake = os.pipe()
    os.set_blocking(wake, False)
    signal.signal(signal.SIGCHLD, _wake_up)
    signal.set_wakeup_fd(wake, warn_on_full_buffer=False)
    me = os.getpid()
    child = os.fork()
    if child == 0:
        try:
            _become(plan, command, me)
        except BaseException:
            traceback.print_exc()
            os._exit(1)
    # Where Landlock is missing, the program could otherwise change this process through /proc.
    _prctl(libc, _PR_SET_DUMPABLE, ctypes.c_ulong(0))
    null = os.open(os.devnull, os.O_WRONLY)
    os.dup2(null, 1)
    status = signal.SIGKILL.value
    while True:
        ready, _, _ = select.select([0, child_ended], [], [])
        if 0 in ready:
            break
        os.read(child_ended, 4096)
        process, ended = os.waitpid(child, os.WNOHANG)
        if process:
            status = ended
            break
    _end_descendants()
    return status


def main() -> None:
    status = _supervise(json.loads(sys.argv[1]), sys.argv[2:])
    if os.WIFSIGNALED(status):
        # End the same way, so that the service sees what the program died of.
        number = os.WTERMSIG(status)
        resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
        if number != signal.SIGKILL:
            signal.signal(number, signal.SIG_DFL)
        os.kill(os.getpid(), number)
    os._exit(os.waitstatus_to_exitcode(status))


if __name__ == "__main__":
    main()
