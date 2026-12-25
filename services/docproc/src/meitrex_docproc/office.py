# Ported from python/office-convert/src/mpa_office_convert/__init__.py of MPA-Corpus,
# Copyright 2026 The MPA-Corpus contributors, Apache License 2.0 (licenses/mpa-corpus-tool). Changed: PDF as the
# only target, OOXML and OpenDocument as sources, asyncio.
"""Office files to PDF with LibreOffice, in a fresh profile per file."""

import signal
from pathlib import Path

import structlog

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.models import Inspected
from meitrex_docproc.process import Limits, find_program, run_tool

log = structlog.get_logger()

#: No macro runs, a link in a document is never updated (Writer counts "never" as 0, Calc as 1), nothing a document
#: refers to is loaded, and fields keep the values stored in the file.
_PROFILE = """<?xml version="1.0" encoding="UTF-8"?>
<oor:items xmlns:oor="http://openoffice.org/2001/registry" xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
<item oor:path="/org.openoffice.Office.Common/Security/Scripting"><prop oor:name="MacroSecurityLevel" oor:op="fuse"><value>3</value></prop></item>
<item oor:path="/org.openoffice.Office.Common/Security/Scripting"><prop oor:name="DisableMacrosExecution" oor:op="fuse"><value>true</value></prop></item>
<item oor:path="/org.openoffice.Office.Common/Security/Scripting"><prop oor:name="BlockUntrustedRefererLinks" oor:op="fuse"><value>true</value></prop></item>
<item oor:path="/org.openoffice.Office.Writer/Content/Update"><prop oor:name="Link" oor:op="fuse"><value>0</value></prop></item>
<item oor:path="/org.openoffice.Office.Writer/Content/Update"><prop oor:name="Field" oor:op="fuse"><value>false</value></prop></item>
<item oor:path="/org.openoffice.Office.Calc/Content/Update"><prop oor:name="Link" oor:op="fuse"><value>1</value></prop></item>
</oor:items>
"""  # noqa: E501


#: LibreOffice ends with this after it has set up a new profile and wants to be started again.
_RESTART = 81


def find_office() -> str | None:
    """The program itself, not its start script: that needs a writable /tmp, and does nothing else we need."""
    script = find_program("soffice")
    if script is None:
        return None
    program = Path(script).resolve().with_name("soffice.bin")
    return str(program) if program.exists() else script


def office_command(program: str, home: Path, *arguments: str) -> list[str]:
    """Profile and sockets are in the temporary directory of the request, so requests cannot meet.

    The path of the sockets is relative to it, because a Unix socket takes about 100 characters only.
    """
    profile = f"-env:UserInstallation={(home / 'profile').as_uri()}"
    return [program, profile, "-env:OSL_SOCKET_PATH=.", *arguments]


async def office_to_pdf(source: Path, what: Inspected, home: Path, limits: Limits) -> Path:
    program = find_office()
    if program is None:
        raise DocprocError(ErrorCode.INTERNAL, "LibreOffice is not installed.")
    profile, out = home / "profile", home / "out"
    (profile / "user").mkdir(parents=True)
    (profile / "user" / "registrymodifications.xcu").write_text(_PROFILE, encoding="utf-8")
    out.mkdir()
    # LibreOffice looks at the extension even when it is told the filter.
    named = source.rename(home / f"document.{what.extension}")  # noqa: ASYNC240
    command = office_command(
        program, home, "--headless", "--invisible", "--norestore", "--nologo", "--nodefault", "--nolockcheck",
        "--nofirststartwizard", f"--infilter={what.import_filter}", "--convert-to", f"pdf:{what.export_filter}",
        "--outdir", str(out), str(named),
    )  # fmt: skip
    ran = await run_tool(command, home, limits)
    if ran.returncode == _RESTART:
        ran = await run_tool(command, home, limits)
    if ran.returncode == -signal.SIGXCPU:
        raise DocprocError(ErrorCode.TIMEOUT, "The conversion took too much CPU time.")
    if ran.returncode == -signal.SIGKILL:
        # Not by us: we would not be here. The machine had no memory left.
        raise DocprocError(ErrorCode.INTERNAL, "The conversion was ended by the system.")
    pdf = out / "document.pdf"
    # Links are not followed: they would lead to whatever a file wants to have stored as its PDF.
    if out.is_symlink() or pdf.is_symlink() or not pdf.is_file() or pdf.stat().st_size == 0:
        # LibreOffice exits with 0 for a file it cannot read, and says little.
        log.warning("conversion_failed", returncode=ran.returncode, stderr=ran.stderr[-500:])
        raise DocprocError(ErrorCode.CONVERSION_FAILED, "LibreOffice could not convert the file.")
    return pdf
