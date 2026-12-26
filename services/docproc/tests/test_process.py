"""The confinement of child processes."""

import asyncio
import os
import signal
import struct
import subprocess
import sys
import time
from pathlib import Path

import pytest

from meitrex_docproc import _launch, process
from meitrex_docproc.errors import DocprocError
from meitrex_docproc.process import Limits, Ran, run_tool, run_worker

LIMITS = Limits(memory_mb=512, output_mb=16, cpu_seconds=30)


def python(code: str, home: Path, limits: Limits = LIMITS) -> Ran:
    return asyncio.run(run_tool([sys.executable, "-I", "-c", code], home, limits))


@pytest.mark.parametrize("family", ["AF_INET", "AF_INET6", "AF_NETLINK", "AF_PACKET", "AF_VSOCK"])
def test_no_network(tmp_path: Path, family: str) -> None:
    ran = python(f"import socket; socket.socket(socket.{family}, socket.SOCK_DGRAM)", tmp_path)
    assert ran.returncode == 1
    assert "PermissionError: [Errno 13]" in ran.stderr


def test_the_filter_reaches_grandchildren(tmp_path: Path) -> None:
    child = "import socket; socket.socket()"
    code = f"import subprocess, sys; print(subprocess.run([sys.executable, '-c', {child!r}]).returncode)"
    assert python(code, tmp_path).stdout.strip() == "1"


def test_unix_sockets_work(tmp_path: Path) -> None:
    assert python("import socket; socket.socketpair(); print('ok')", tmp_path).stdout == "ok\n"


def test_the_environment_is_empty(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("DOCPROC_TOKEN", "topsecret")
    ran = python("import os; print(os.environ)", tmp_path)
    assert ran.returncode == 0
    assert "topsecret" not in ran.stdout
    assert str(tmp_path) in ran.stdout


def test_memory_is_limited(tmp_path: Path) -> None:
    ran = python("b = bytearray(600 * 1024 * 1024)", tmp_path)
    assert ran.returncode == 1
    assert "MemoryError" in ran.stderr


def test_file_size_is_limited(tmp_path: Path) -> None:
    ran = python("open('big', 'wb').write(bytes(20 * 1024 * 1024))", tmp_path)
    assert ran.returncode != 0
    assert (tmp_path / "big").stat().st_size <= 16 * 1024 * 1024


# --- files of others, other processes -------------------------------------------------------------------------------


@pytest.mark.parametrize(
    "attempt",
    [
        "print(os.listdir(other))",
        "print(open(other + '/source').read())",
        "open(other + '/source', 'w').write('x')",
        "open(other + '/new', 'w')",
        "os.truncate(other + '/source', 0)",
        "os.remove(other + '/source')",
        "os.rename(other + '/source', 'mine')",
        "os.link(other + '/source', 'mine')",
        # what the service would follow when it takes the result
        "os.symlink(other + '/source', 'mine')",
        "os.mkfifo('mine')",
        "print(os.listdir(os.path.dirname(other)))",
        "print(os.listdir('/proc'))",
        "print(open('/proc/self/environ').read())",
        "open('/tmp/left-behind', 'w')",
        "open('/dev/shm/left-behind', 'w')",
    ],
)
def test_only_the_own_directory_can_be_reached(tmp_path: Path, attempt: str) -> None:
    other, home = tmp_path / "job-other", tmp_path / "job-own"
    other.mkdir()
    home.mkdir()
    (other / "source").write_text("topsecret")
    ran = python(f"import os; other = {str(other)!r}; {attempt}", home)
    assert ran.returncode == 1
    # The last one is how Landlock refuses a link between directories.
    refusals = ("PermissionError", "Read-only file system", "Invalid cross-device link")
    assert any(refusal in ran.stderr for refusal in refusals), ran.stderr
    assert "topsecret" not in ran.stdout
    assert [file.name for file in other.iterdir()] == ["source"]
    assert (other / "source").read_text() == "topsecret"
    assert list(home.iterdir()) == []


def test_the_own_directory_can_be_used(tmp_path: Path) -> None:
    code = (
        "import os, socket; os.makedirs('a/b'); open('a/x', 'w').write('1'); os.rename('a/x', 'a/b/y');"
        "socket.socket(socket.AF_UNIX).bind('s'); os.remove('s'); print(open('a/b/y').read())"
    )
    assert python(code, tmp_path).stdout == "1\n"


def test_only_sockets_in_the_shared_temporary_directory(tmp_path: Path) -> None:
    if not os.access("/tmp", os.W_OK):
        pytest.skip("/tmp is not writable")
    code = "import os, socket; n = f'/tmp/test-{os.getpid()}'; socket.socket(socket.AF_UNIX).bind(n); os.remove(n)"
    assert python(code, tmp_path).returncode == 0
    for forbidden in ("open('/tmp/file', 'w')", "os.mkdir('/tmp/folder')", "os.listdir('/tmp')"):
        assert "PermissionError" in python(f"import os; {forbidden}", tmp_path).stderr


def test_a_worker_writes_nothing(tmp_path: Path) -> None:
    confined = process._confined  # pyright: ignore[reportPrivateUsage]

    async def attempt() -> str:
        argv = [sys.executable, "-I", "-c", "open('document.pdf', 'w')"]
        async with confined(argv, tmp_path, LIMITS, writes=False) as (_, _, stderr):
            return await stderr

    assert "PermissionError" in asyncio.run(attempt())
    assert list(tmp_path.iterdir()) == []


@pytest.mark.parametrize(
    "attempt",
    [
        "os.kill(target, 9)",
        "os.kill(target, 19)",
        "os.killpg(os.getpgid(target), 9)",
        "signal.pidfd_send_signal(os.pidfd_open(target), 9)",
        "fcntl.fcntl(0, fcntl.F_SETOWN, target)",
        "fcntl.fcntl(0, 10, 9)",
        "fcntl.ioctl(0, 0x8901, target.to_bytes(4, sys.byteorder))",
        "resource.prlimit(target, resource.RLIMIT_CPU, (0, 0))",
        "os.setpriority(os.PRIO_PROCESS, target, 19)",
        "os.sched_setaffinity(target, {0})",
        "os.sched_setscheduler(target, os.SCHED_IDLE, os.sched_param(0))",
        "print(open(f'/proc/{target}/environ').read())",
        "open(f'/proc/{target}/mem', 'r+b')",
    ],
)
def test_other_processes_are_out_of_reach(tmp_path: Path, attempt: str) -> None:
    # Stands for an init process or a program of another request: it has the same user and hides nothing.
    environment = {**os.environ, "DOCPROC_TOKEN": "topsecret"}
    target = subprocess.Popen(["sleep", "60"], env=environment, start_new_session=True)
    try:
        code = f"import fcntl, os, resource, signal, sys; target = {target.pid}; {attempt}"
        ran = python(code, tmp_path)
        assert ran.returncode == 1
        assert "PermissionError" in ran.stderr
        assert "topsecret" not in ran.stdout
        assert target.poll() is None
        assert Path(f"/proc/{target.pid}/stat").read_text().split()[2] in "SR"
    finally:
        target.kill()
        target.wait()


def test_no_semaphores_that_stay(tmp_path: Path) -> None:
    ran = python("import ctypes; print(ctypes.CDLL(None).semget(0, 1, 0o600))", tmp_path)
    assert ran.stdout.strip() == "-1"


def running(marker: str) -> list[str]:
    found: list[str] = []
    for file in Path("/proc").glob("[0-9]*/cmdline"):
        try:
            command = file.read_bytes().decode("utf-8", "replace")
        except OSError:
            continue
        if marker in command and str(os.getpid()) != file.parent.name:
            found.append(command)
    return found


def used_processes() -> int:
    """How many the user has, as the kernel counts: with threads, and with other containers."""
    code = """
import os, resource
for limit in range(50, 10000, 50):
    resource.setrlimit(resource.RLIMIT_NPROC, (limit, resource.getrlimit(resource.RLIMIT_NPROC)[1]))
    try:
        if os.fork() == 0:
            os._exit(0)
        print(limit)
        break
    except BlockingIOError:
        pass
"""
    return int(subprocess.run([sys.executable, "-I", "-c", code], capture_output=True, check=True).stdout)


#: What a child does that wants to stay. It runs until it is killed.
_ESCAPES = {
    "session": "os.setsid(); stay()",
    "double fork": "os.setsid(); os.fork() and os._exit(0); stay()",
    "ignored signals": "[signal.signal(n, signal.SIG_IGN) for n in range(1, 32) if n not in (9, 17, 19)]; stay()",
    # Each one lives for a moment only, so no list of processes is ever right.
    "flood": """
for _ in range(5): os.fork()
open('escaped', 'w')
while True:
    try:
        if os.fork(): os._exit(0)
    except OSError: pass
""",
}


@pytest.mark.parametrize("escape", _ESCAPES)
@pytest.mark.parametrize("ending", ["exit", "cancel"])
def test_nothing_survives_its_request(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, escape: str, ending: str
) -> None:
    if escape == "flood":
        monkeypatch.setattr(process, "_PROCESSES", used_processes() + 150)
    marker = f"escape-{os.getpid()}-{time.monotonic_ns()}"
    code = f"""
import os, signal, time
marker = "{marker}"
def stay():
    open('escaped', 'w')
    time.sleep(60)
if os.fork() == 0:
    exec({_ESCAPES[escape]!r})
while not os.path.exists('escaped') or {ending == "cancel"}:
    time.sleep(0.01)
time.sleep(0.2)
"""

    async def request() -> None:
        async with asyncio.timeout(2 if ending == "cancel" else 20):
            ran = await run_tool([sys.executable, "-I", "-c", code], tmp_path, LIMITS)
            assert (ran.returncode, ran.stderr) == (0, "")

    if ending == "cancel":
        with pytest.raises(TimeoutError):
            asyncio.run(request())
    else:
        asyncio.run(request())
    assert (tmp_path / "escaped").exists()
    assert running(marker) == []


def test_processes_are_limited(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(process, "_PROCESSES", used_processes() + 100)
    code = """
import os, time
for n in range(500):
    if os.fork() == 0:
        time.sleep(60)
"""
    ran = python(code, tmp_path)
    assert ran.returncode == 1
    assert "BlockingIOError" in ran.stderr


def test_nothing_survives_the_service(tmp_path: Path) -> None:
    marker = f"orphan-{os.getpid()}-{time.monotonic_ns()}"
    child = f"import os, time; '{marker}'; os.fork() or os.setsid(); open('ready', 'w'); time.sleep(60)"
    code = f"""
import asyncio, sys
from pathlib import Path
from meitrex_docproc.process import Limits, run_tool
asyncio.run(run_tool([sys.executable, "-I", "-c", {child!r}], Path({str(tmp_path)!r}), Limits(512, 16, 30)))
"""
    service = subprocess.Popen([sys.executable, "-c", code])
    while not (tmp_path / "ready").exists():
        assert service.poll() is None
        time.sleep(0.02)
    service.kill()
    service.wait()
    for _ in range(100):
        if not running(marker):
            return
        time.sleep(0.05)
    raise AssertionError(running(marker))


def test_the_reason_of_a_death_is_reported(tmp_path: Path) -> None:
    assert python("import ctypes; ctypes.string_at(0)", tmp_path).returncode == -signal.SIGSEGV
    assert python("import sys; sys.exit(7)", tmp_path).returncode == 7
    # At least a second of CPU time, whatever is asked for.
    ran = python("while True: pass", tmp_path, Limits(memory_mb=512, output_mb=16, cpu_seconds=0))
    assert ran.returncode == -signal.SIGXCPU


@pytest.mark.parametrize("machine", ["x86_64", "aarch64"])
def test_the_filter_of_both_machines(machine: str) -> None:
    """Runs the program, because the tests run on one of them only."""
    code = list(struct.iter_unpack("=HBBI", _launch._filter(machine)))  # pyright: ignore[reportPrivateUsage]
    arch = {"x86_64": 0xC000003E, "aarch64": 0xC00000B7}

    def verdict(call: int, first: int = 0, second: int = 0, on: str = machine) -> str:
        data = struct.pack("=IIQQQ", call, arch[on], 0, first, second)
        at = value = 0
        while True:
            operation, if_true, if_false, operand = code[at]
            at += 1
            if operation == 0x20:
                (value,) = struct.unpack_from("=I", data, operand)
            elif operation == 0x15:
                at += if_true if value == operand else if_false
            elif operation == 0x35:
                at += if_true if value >= operand else if_false
            else:
                assert operation == 0x06
                return {0x7FFF0000: "allow", 0x80000000: "kill", 0x0005000D: "refuse"}[operand]

    #        socket prlimit fcntl ioctl read  kill
    numbers = {"x86_64": (41, 302, 72, 16, 0, 62), "aarch64": (198, 261, 25, 29, 63, 129)}[machine]
    socket, prlimit, fcntl, ioctl, read, kill = numbers
    assert [verdict(socket, family) for family in (1, 2, 10, 16)] == ["allow", "refuse", "refuse", "refuse"]
    assert [verdict(prlimit, pid) for pid in (0, 1)] == ["allow", "refuse"]
    assert [verdict(fcntl, 0, command) for command in (1, 3, 8, 10, 15)] == ["allow"] * 2 + ["refuse"] * 3
    assert [verdict(ioctl, 0, command) for command in (0x5401, 0x8901, 0x8902)] == ["allow"] + ["refuse"] * 2
    assert [verdict(read), verdict(kill), verdict(425)] == ["allow", "refuse", "refuse"]
    assert verdict(read, on="aarch64" if machine == "x86_64" else "x86_64") == "kill"


# --- the end --------------------------------------------------------------------------------------------------------


def test_cancelling_kills_the_whole_group(tmp_path: Path) -> None:
    code = (
        "import subprocess, sys, time;"
        "p = subprocess.Popen([sys.executable, '-c', 'import time; time.sleep(60)']);"
        "open('pid', 'w').write(str(p.pid)); time.sleep(60)"
    )

    async def cancelled() -> None:
        async with asyncio.timeout(3):
            await run_tool([sys.executable, "-I", "-c", code], tmp_path, LIMITS)

    started = time.monotonic()
    with pytest.raises(TimeoutError):
        asyncio.run(cancelled())
    assert time.monotonic() - started < 8
    status = Path(f"/proc/{(tmp_path / 'pid').read_text()}/stat")
    # In a container without an init process the killed process may stay as a zombie.
    assert not status.exists() or status.read_text().split()[2] == "Z"


@pytest.mark.skipif(not Path("/proc").exists(), reason="needs /proc")
def test_a_dying_worker_is_an_error(tmp_path: Path) -> None:
    async def lines() -> None:
        async for _ in run_worker("unknown", {}, tmp_path, LIMITS):
            pass

    with pytest.raises(DocprocError) as error:
        asyncio.run(lines())
    assert error.value.code == "INTERNAL"
    assert os.listdir(tmp_path) == ["unknown.json"]  # noqa: PTH208
