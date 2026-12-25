"""An object storage and the service itself, both on real sockets."""

import json
import shutil
import threading
import time
from collections.abc import Callable, Generator, Iterator
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, override

import httpx
import pytest
import uvicorn

from meitrex_docproc.app import create_app
from meitrex_docproc.settings import Settings

TOKEN = "test-token"


def pytest_collection_modifyitems(items: list[pytest.Item]) -> None:
    for marker, program in (("office", "soffice"), ("media", "ffmpeg")):
        if shutil.which(program) is None:
            skip = pytest.mark.skip(reason=f"{program} is not installed; run the tests in the image")
            for item in items:
                if item.get_closest_marker(marker):
                    item.add_marker(skip)


class Storage:
    """Objects by path. ``answers`` replaces an object with a status, ``delays`` makes it slow."""

    def __init__(self) -> None:
        self.objects: dict[str, bytes] = {}
        self.answers: dict[str, int] = {}
        self.delays: dict[str, float] = {}
        self.requests: list[tuple[str, str]] = []
        self.headers: dict[str, dict[str, str]] = {}
        storage = self

        class Handler(BaseHTTPRequestHandler):
            @override
            def log_message(self, format: str, *args: object) -> None:
                pass

            def _answer(self, status: int, body: bytes = b"") -> None:
                self.send_response(status)
                if 300 <= status < 400:
                    self.send_header("Location", f"{storage.url}/secret")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def do_GET(self) -> None:
                path = self.path.partition("?")[0]
                storage.requests.append(("GET", path))
                time.sleep(storage.delays.get(path, 0))
                if path in storage.answers:
                    self._answer(storage.answers[path])
                elif path in storage.objects:
                    self._answer(200, storage.objects[path])
                else:
                    self._answer(404)

            def do_PUT(self) -> None:
                path = self.path.partition("?")[0]
                body = self.rfile.read(int(self.headers["Content-Length"]))
                storage.requests.append(("PUT", path))
                storage.headers[path] = dict(self.headers.items())
                if path not in storage.answers:
                    storage.objects[path] = body
                self._answer(storage.answers.get(path, 200))

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.url = f"http://127.0.0.1:{self.server.server_port}"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def put(self, name: str, content: bytes) -> str:
        """Store an object and give its presigned URL."""
        self.objects[f"/bucket/{name}"] = content
        return self.link(name)

    def link(self, name: str) -> str:
        return f"{self.url}/bucket/{name}?X-Amz-Signature=topsecret"


class Service:
    def __init__(self, url: str, work_dir: Path) -> None:
        self.work_dir = work_dir
        self.client = httpx.Client(base_url=url, headers={"Authorization": f"Bearer {TOKEN}"}, timeout=300)

    def lines(self, path: str, body: dict[str, Any]) -> list[dict[str, Any]]:
        """All lines but heartbeats of an answer that must have started well."""
        response = self.client.post(path, json=body)
        assert response.status_code == 200, response.text
        assert response.headers["content-type"] == "application/x-ndjson"
        lines = [json.loads(line) for line in response.text.splitlines()]
        return [line for line in lines if line["type"] != "heartbeat"]

    def error(self, path: str, body: dict[str, Any]) -> tuple[int, str, bool]:
        """Status, code and retryable of an error, wherever it was reported."""
        response = self.client.post(path, json=body)
        error = json.loads(response.text.splitlines()[-1])
        assert error["type"] == "error"
        assert "topsecret" not in response.text
        return response.status_code, error["code"], error["retryable"]

    def wait_until_idle(self) -> None:
        """All temporary directories are gone."""
        for _ in range(200):
            if not list(self.work_dir.glob("job-*")):
                return
            time.sleep(0.05)
        raise AssertionError(f"left over: {list(self.work_dir.iterdir())}")


type StartService = Callable[..., Service]


@pytest.fixture(scope="session")
def storage() -> Iterator[Storage]:
    storage = Storage()
    yield storage
    storage.server.shutdown()


@contextmanager
def _running(settings: Settings) -> Generator[Service]:
    server = uvicorn.Server(uvicorn.Config(create_app(settings), host="127.0.0.1", port=0, log_level="warning"))
    thread = threading.Thread(target=server.run)
    thread.start()
    while not server.started:
        assert thread.is_alive()
        time.sleep(0.01)
    port = server.servers[0].sockets[0].getsockname()[1]
    service = Service(f"http://127.0.0.1:{port}", settings.work_dir)
    try:
        yield service
    finally:
        service.client.close()
        server.should_exit = True
        thread.join()


def _settings(storage: Storage, work_dir: Path, **changes: Any) -> Settings:
    values: dict[str, Any] = {"token": TOKEN, "allowed_urls": f"{storage.url}/bucket/", "work_dir": work_dir}
    return Settings(**(values | changes))


@pytest.fixture(scope="session")
def service(storage: Storage, tmp_path_factory: pytest.TempPathFactory) -> Iterator[Service]:
    with _running(_settings(storage, tmp_path_factory.mktemp("work"), max_concurrent=4)) as service:
        yield service


@pytest.fixture
def start_service(storage: Storage, tmp_path: Path) -> Iterator[StartService]:
    """A service of its own with other settings."""
    running: list[Any] = []

    def start(**changes: Any) -> Service:
        context = _running(_settings(storage, tmp_path / "work", **changes))
        service = context.__enter__()
        running.append(context)
        return service

    yield start
    for context in running:
        context.__exit__(None, None, None)
