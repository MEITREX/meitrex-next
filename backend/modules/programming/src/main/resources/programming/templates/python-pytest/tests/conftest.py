"""Keeps the student's code out of the process that writes the results. Do not remove this."""

import os
import shutil
import signal
import sys

import pytest

if "PYTEST_XDIST_WORKER" in os.environ:
    sys.path.insert(0, "assignment/src")

    @pytest.hookimpl(tryfirst=True)
    def pytest_sessionfinish(session):
        """Reports a failure that nobody sees. If it comes out as passed, the student's code has changed pytest."""
        for item in session.items[:1]:
            call = pytest.CallInfo.from_call(lambda: pytest.fail("control"), "call")
            report = item.ihook.pytest_runtest_makereport(item=item, call=call)
            plugins = session.config.pluginmanager
            sender = [plugin for plugin in plugins.get_plugins() if type(plugin).__name__ == "WorkerInteractor"]
            plugins.subset_hook_caller("pytest_runtest_logreport", sender)(report=report)
            session.config.workeroutput["results_changed"] = report.passed

else:
    results_changed = []

    def pytest_testnodedown(node):
        results_changed.append(getattr(node, "workeroutput", {}).get("results_changed", False))

    @pytest.hookimpl(tryfirst=True)
    def pytest_sessionfinish(session):
        os.kill(-1, signal.SIGKILL)  # everything but this process
        try:
            if os.path.lexists("results"):
                shutil.rmtree("results")
        except OSError:
            os._exit(200)  # somebody protects files with results; the build fails
        if any(results_changed):
            session.exitstatus = 100  # the results count, but staff see a warning
