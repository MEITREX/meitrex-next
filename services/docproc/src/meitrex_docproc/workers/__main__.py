"""``python -m meitrex_docproc.workers <name> <parameters.json>``: lines of JSON on the standard output."""

import importlib
import json
import sys
import traceback
from pathlib import Path

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.models import Failure, Finished
from meitrex_docproc.workers.output import Output

_NAMES = ("inspect", "pdf", "image", "media", "match")


def _where() -> str:
    return traceback.format_exc()[-2000:]


def main() -> None:
    name, parameter_file = sys.argv[1:]
    if name not in _NAMES:
        raise SystemExit(f"unknown worker {name}")
    output = Output()
    module = importlib.import_module(f"meitrex_docproc.workers.{name}")
    # Errors are said here and not by the exit status: other threads would delay the exit.
    try:
        warnings = module.run(json.loads(Path(parameter_file).read_text(encoding="utf-8")), output)
    except DocprocError as error:
        output.send(Failure(code=error.code, message=error.message))
    except MemoryError:
        message = "The file needs more memory than allowed."
        output.send(Failure(code=ErrorCode.TOO_LARGE, message=message))
    except OSError:
        # The machine: no more processes, a disk that does not answer.
        output.send(Failure(code=ErrorCode.INTERNAL, message=f"The {name} worker failed.", detail=_where()))
    except Exception:
        # Anything else comes from the file, and the same file would do it again.
        output.send(Failure(code=ErrorCode.CORRUPT, message="The file could not be processed.", detail=_where()))
    else:
        output.send(Finished(warnings=warnings))


if __name__ == "__main__":
    main()
