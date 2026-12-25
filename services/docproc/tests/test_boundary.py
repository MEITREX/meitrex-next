"""What reaches the service: tokens, URLs, requests, errors, heartbeats, load."""

import json
import os
import subprocess
import sys
import threading
import time
from typing import Any

import pytest
from pydantic import ValidationError

from conftest import TOKEN, Service, StartService, Storage
from files import pdf
from meitrex_docproc import app, jobs
from meitrex_docproc.errors import DocprocError
from meitrex_docproc.memory import request_mb
from meitrex_docproc.settings import Settings
from meitrex_docproc.urls import UrlPrefix, check_url


@pytest.mark.parametrize("header", [None, "", "Bearer", "Bearer wrong", f"Basic {TOKEN}", f"Bearer {TOKEN}x", TOKEN])
@pytest.mark.parametrize("path", ["/v1/documents", "/v1/unknown", "/docs"])
def test_without_the_token_nothing_is_read(service: Service, header: str | None, path: str) -> None:
    headers = {} if header is None else {"Authorization": header}
    del service.client.headers["Authorization"]
    try:
        response = service.client.post(path, content=b"not even JSON", headers=headers)
    finally:
        service.client.headers["Authorization"] = f"Bearer {TOKEN}"
    assert response.status_code == 401
    assert response.json()["code"] == "UNAUTHORIZED"


def test_open_paths(service: Service) -> None:
    del service.client.headers["Authorization"]
    try:
        assert service.client.get("/healthz").json() == {"status": "ok"}
        assert "docproc_running" in service.client.get("/metrics").text
        assert service.client.get("/readyz").status_code in (200, 503)
    finally:
        service.client.headers["Authorization"] = f"Bearer {TOKEN}"


@pytest.mark.office
@pytest.mark.media
def test_ready_when_the_programs_run(service: Service) -> None:
    response = service.client.get("/readyz")
    for _ in range(300):
        if response.status_code == 200:
            break
        time.sleep(0.1)
        response = service.client.get("/readyz")
    # Open to everybody, so it says nothing about versions.
    assert response.json() == {"status": "ok"}


ALLOWED = (UrlPrefix.parse("http://rustfs:9000"), UrlPrefix.parse("https://files.example.org/meitrex/"))


@pytest.mark.parametrize(
    "url",
    [
        "http://rustfs:9000/bucket/a.pdf?X-Amz-Signature=1",
        "http://RUSTFS:9000/bucket/a.pdf",
        "https://files.example.org/meitrex/a%20b.pdf",
        "https://files.example.org:443/meitrex/a..b.pdf",
    ],
)
def test_storage_urls_are_allowed(url: str) -> None:
    check_url(url, ALLOWED)


@pytest.mark.parametrize(
    "url",
    [
        "http://rustfs:9000@evil.example/a",
        "http://rustfs:9000.evil.example/a",
        "http://rustfs:9001/a",
        "http://rustfs/a",
        "https://rustfs:9000/a",
        "http://user:pw@rustfs:9000/a",
        "http://evil.example\\@rustfs:9000/a",
        "http://evil.example#@rustfs:9000/a",
        "http://169.254.169.254/latest/meta-data",
        "http://[::ffff:127.0.0.1]:9000/a",
        "file:///etc/passwd",
        "ftp://rustfs:9000/a",
        "//rustfs:9000/a",
        "https://files.example.org/other/a.pdf",
        "https://files.example.org/meitrexx/a.pdf",
        "https://files.example.org/meitrex/../other/a.pdf",
        "https://files.example.org/meitrex/%2e%2E/other/a.pdf",
        "https://files.example.org/meitrex/%2e%2e%2fother/a.pdf",
        "http://rustfs:9000/a\r\nHost: evil",
        "http://rustfs:9000/a b",
        "",
    ],
)
def test_other_urls_are_not_allowed(url: str) -> None:
    with pytest.raises(DocprocError) as error:
        check_url(url, ALLOWED)
    assert error.value.code == "URL_NOT_ALLOWED"


@pytest.mark.parametrize("path", ["/v1/documents", "/v1/media", "/v1/conversions/pdf"])
def test_no_request_leaves_for_a_foreign_url(service: Service, storage: Storage, path: str) -> None:
    before = len(storage.requests)
    good, bad = storage.link("x"), storage.url + "/other-bucket/x"
    assert service.error(path, {"source": {"url": bad}, "pdfOutput": {"url": good}}) == (
        403,
        "URL_NOT_ALLOWED",
        False,
    )
    if path != "/v1/media":
        body = {"source": {"url": good}, "pdfOutput": {"url": bad}}
        assert service.error(path, body) == (403, "URL_NOT_ALLOWED", False)
    assert len(storage.requests) == before


def test_redirects_are_not_followed(service: Service, storage: Storage) -> None:
    storage.answers["/bucket/moved"] = 302
    body = {"source": {"url": storage.link("moved")}}
    assert service.error("/v1/documents", body) == (502, "SOURCE_UNAVAILABLE", True)
    assert ("GET", "/secret") not in storage.requests


@pytest.mark.parametrize("settings", [{"token": " "}, {"allowed_urls": ""}, {"allowed_urls": "rustfs:9000"}])
def test_unsafe_settings_stop_the_start(settings: dict[str, str]) -> None:
    with pytest.raises(ValidationError):
        Settings(**({"token": "t", "allowed_urls": "http://rustfs:9000/"} | settings))  # pyright: ignore


@pytest.mark.parametrize(
    "body",
    [
        "{",
        "[]",
        "{}",
        '{"source": {}}',
        '{"source": {"url": "http://topsecret"}, "thumbnail": {"maxWidth": 999999}}',
        '{"source": {"url": "http://topsecret"}, "limits": {"maxBytes": -1}}',
        '{"source": {"url": "http://topsecret"}, "image": {"when": "SOMETIMES", "maxWidth": 640}}',
    ],
)
def test_invalid_requests(service: Service, body: str) -> None:
    response = service.client.post("/v1/documents", content=body, headers={"Content-Type": "application/json"})
    assert response.status_code == 400
    error = response.json()
    assert (error["type"], error["code"], error["retryable"]) == ("error", "INVALID_REQUEST", False)
    assert "topsecret" not in response.text


def test_large_bodies_are_refused(service: Service) -> None:
    response = service.client.post("/v1/documents", content=b" " * (1024 * 1024 + 1))
    assert (response.status_code, response.json()["code"]) == (413, "TOO_LARGE")
    chunked = service.client.post("/v1/documents", content=(b" " * 65536 for _ in range(20)))
    assert (chunked.status_code, chunked.json()["code"]) == (413, "TOO_LARGE")


def test_heartbeats_while_waiting(service: Service, storage: Storage, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(jobs, "HEARTBEAT_SECONDS", 0.1)
    url = storage.put("slow.pdf", pdf(["one"]))
    storage.delays["/bucket/slow.pdf"] = 1
    response = service.client.post("/v1/documents", json={"source": {"url": url}})
    types = [json.loads(line)["type"] for line in response.text.splitlines()]
    assert types[:3] == ["heartbeat"] * 3
    assert [kind for kind in types if kind != "heartbeat"] == ["meta", "page", "done"]


def test_late_errors_are_the_last_line(service: Service, storage: Storage, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(jobs, "HEARTBEAT_SECONDS", 0.1)
    url = storage.put("late.pdf", b"%PDF-1.4 but nothing else")
    storage.delays["/bucket/late.pdf"] = 0.5
    assert service.error("/v1/documents", {"source": {"url": url}}) == (200, "CORRUPT", False)


def test_a_full_worker_says_so(start_service: StartService, storage: Storage) -> None:
    service = start_service(max_concurrent=1)
    url = storage.put("busy.pdf", pdf(["one"]))
    storage.delays["/bucket/busy.pdf"] = 1.5
    answers: list[Any] = []
    first = threading.Thread(target=lambda: answers.append(service.lines("/v1/documents", {"source": {"url": url}})))
    first.start()
    time.sleep(0.5)
    response = service.client.post("/v1/documents", json={"source": {"url": url}})
    assert (response.status_code, response.json()["code"], response.json()["retryable"]) == (
        503,
        "BUSY",
        True,
    )
    assert int(response.headers["retry-after"]) > 0
    first.join()
    assert answers[0][-1]["type"] == "done"
    storage.delays.clear()
    assert service.lines("/v1/documents", {"source": {"url": url}})[-1]["type"] == "done"


@pytest.mark.parametrize("path", ["/v1/documents", "/v1/conversions/pdf"])
def test_time_limit(start_service: StartService, storage: Storage, path: str) -> None:
    service = start_service(document_timeout_seconds=0.5)
    url = storage.put("endless.pdf", pdf(["one"]))
    storage.delays["/bucket/endless.pdf"] = 2
    body = {"source": {"url": url}, "pdfOutput": {"url": storage.link("endless-out.pdf")}}
    # The storage was slow, not the file.
    assert service.error(path, body) == (502, "SOURCE_UNAVAILABLE", True)
    service.wait_until_idle()


def test_recordings_leave_a_slot_for_documents(start_service: StartService, storage: Storage) -> None:
    service = start_service(max_concurrent=2)
    url, document = storage.put("long.mp4", b"x"), storage.put("short.pdf", pdf(["one"]))
    storage.delays["/bucket/long.mp4"] = 2
    first = threading.Thread(target=lambda: service.client.post("/v1/media", json={"source": {"url": url}}))
    first.start()
    time.sleep(0.5)
    assert service.error("/v1/media", {"source": {"url": url}}) == (503, "BUSY", True)
    assert service.lines("/v1/documents", {"source": {"url": document}})[-1]["type"] == "done"
    first.join()
    service.wait_until_idle()
    # The slot was given back.
    assert service.error("/v1/media", {"source": {"url": url}}) == (415, "UNSUPPORTED_TYPE", False)


def test_without_landlock(start_service: StartService, storage: Storage, monkeypatch: pytest.MonkeyPatch) -> None:
    """On request the service works without it, but then no two files are there at the same time."""
    monkeypatch.setattr(app, "landlock_version", lambda: 0)
    service = start_service(max_concurrent=4, require_landlock=False)
    url = storage.put("alone.pdf", pdf(["one"]))
    storage.delays["/bucket/alone.pdf"] = 1
    first = threading.Thread(target=lambda: service.client.post("/v1/documents", json={"source": {"url": url}}))
    first.start()
    time.sleep(0.3)
    assert service.error("/v1/documents", {"source": {"url": url}}) == (503, "BUSY", True)
    first.join()


@pytest.mark.parametrize(("container", "requests", "each"), [(6144, 2, 2688), (4096, 2, 1664), (64000, 2, 3072)])
def test_memory_of_all_requests_fits_into_the_container(container: int, requests: int, each: int) -> None:
    assert request_mb(container, requests) == each
    assert requests * each < container


def test_a_client_that_leaves_stops_the_work(start_service: StartService, storage: Storage) -> None:
    service = start_service(max_concurrent=1)
    url = storage.put("many.pdf", pdf([f"page {n}" for n in range(300)]))
    body = {"source": {"url": url}, "thumbnail": {"maxWidth": 1600, "quality": 80}, "features": True}
    with service.client.stream("POST", "/v1/documents", json=body) as response:
        assert json.loads(next(response.iter_lines()))["type"] == "meta"
    started = time.monotonic()
    service.wait_until_idle()
    assert time.monotonic() - started < 5
    small = storage.put("small.pdf", pdf(["one"]))
    assert service.lines("/v1/documents", {"source": {"url": small}})[-1]["type"] == "done"


@pytest.mark.skipif(os.getuid() == 0, reason="root may read everything")
def test_children_cannot_read_the_token(tmp_path: Any) -> None:
    environment = {
        **os.environ,
        "DOCPROC_TOKEN": "t",
        "DOCPROC_ALLOWED_URLS": "http://rustfs:9000/",
        "DOCPROC_WORK_DIR": str(tmp_path / "work"),
        "DOCPROC_HOST": "127.0.0.1",
        "DOCPROC_PORT": "0",
    }
    process = subprocess.Popen([sys.executable, "-m", "meitrex_docproc"], env=environment, stderr=subprocess.PIPE)
    try:
        assert process.stderr is not None
        for line in process.stderr:
            if b"running on" in line:
                break
        with pytest.raises(PermissionError), open(f"/proc/{process.pid}/environ", "rb") as file:  # noqa: PTH123
            file.read()
    finally:
        process.terminate()
        assert process.wait(timeout=30) in (0, -15)
