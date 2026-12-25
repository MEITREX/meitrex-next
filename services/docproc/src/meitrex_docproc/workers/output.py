"""The channel from a worker to the service."""

import os
import threading

from meitrex_docproc.models import Model


class Output:
    def __init__(self) -> None:
        # Libraries print to the standard output now and then; from here on that goes to the error output.
        self._file = os.fdopen(os.dup(1), "wb", buffering=0)
        os.dup2(2, 1)
        self._lock = threading.Lock()

    def send(self, line: Model) -> None:
        data = memoryview(line.model_dump_json(by_alias=True).encode() + b"\n")
        with self._lock:
            while data:
                data = data[self._file.write(data) :]
