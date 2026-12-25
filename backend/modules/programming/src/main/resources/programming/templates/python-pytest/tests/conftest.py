"""Keeps the student's code out of the process that writes the results. Do not remove this."""

import os
import shutil
import signal
import sys

import pytest

if "PYTEST_XDIST_WORKER" in os.environ:
    sys.path.insert(0, "assignment/src")
else:

    @pytest.hookimpl(tryfirst=True)
    def pytest_sessionfinish():
        os.kill(-1, signal.SIGKILL)  # everything but this process
        try:
            if os.path.lexists("results"):
                shutil.rmtree("results")
        except OSError:
            os._exit(200)  # somebody protects files with results; the build fails
