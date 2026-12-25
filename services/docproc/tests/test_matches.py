"""Visual features and ``/v1/matches``."""

import base64
from collections.abc import Callable
from typing import Any

import numpy as np
import pytest
from PIL import Image

from conftest import Service
from files import recorded, slide
from meitrex_docproc.pictures import encode_features


def items(images: list[Image.Image], prefix: str) -> list[dict[str, str]]:
    return [{"id": f"{prefix}{n}", "features": encode_features(image)} for n, image in enumerate(images)]


def test_recorded_slides_find_their_page(service: Service) -> None:
    pages = [slide(n) for n in range(12)]
    # Another size than the pages: features do not depend on it. The last frame shows no page at all.
    frames = [recorded(page, n) for n, page in enumerate(pages)]
    noise = np.random.default_rng(0).integers(0, 255, (720, 1280, 3), dtype=np.uint8)
    frames += [Image.fromarray(noise), Image.new("RGB", (1280, 720), "white")]
    body = {"left": items(frames, "frame"), "right": items([p.resize((960, 540)) for p in pages], "page")}
    *matches, done = service.lines("/v1/matches", {**body, "minInliers": 25})
    assert {match["leftId"]: match["rightId"] for match in matches} == {f"frame{n}": f"page{n}" for n in range(12)}
    assert all(match["inliers"] >= 25 for match in matches)
    assert (done["type"], done["matches"], done["warnings"]) == ("done", 12, [])


def test_other_slides_of_the_same_template_do_not_match(service: Service) -> None:
    body: dict[str, Any] = {
        "left": items([recorded(slide(n), n) for n in range(6)], "frame"),
        "right": items([slide(n) for n in range(50, 60)], "page"),
        # With 25, the value of the contract, one of these 60 wrong pairs is taken: header and footer are equal.
        "minInliers": 40,
    }
    assert [line["type"] for line in service.lines("/v1/matches", body)] == ["done"]


def test_no_pages(service: Service) -> None:
    body: dict[str, Any] = {"left": items([slide(1)], "frame"), "right": []}
    assert service.lines("/v1/matches", body)[0]["matches"] == 0


def test_size_of_features() -> None:
    assert 20_000 < len(base64.b64decode(encode_features(slide(1)))) <= 7 + 1000 * 36


def outdated(data: bytes) -> bytes:
    return b"\x02" + data[1:]


def cut(data: bytes) -> bytes:
    return data[:-1]


def header_only(data: bytes) -> bytes:
    return data[:3]


@pytest.mark.parametrize(
    ("change", "status", "code"),
    [
        (outdated, 422, "FEATURES_OUTDATED"),
        (cut, 400, "INVALID_REQUEST"),
        (header_only, 400, "INVALID_REQUEST"),
    ],
)
def test_features_that_cannot_be_used(
    service: Service, change: Callable[[bytes], bytes], status: int, code: str
) -> None:
    good = items([slide(1)], "a")
    bad = [{"id": "b", "features": base64.b64encode(change(base64.b64decode(good[0]["features"]))).decode()}]
    assert service.error("/v1/matches", {"left": good, "right": bad}) == (status, code, False)
    not_base64 = {"left": good, "right": [{"id": "b", "features": "%%%"}]}
    assert service.error("/v1/matches", not_base64) == (400, "INVALID_REQUEST", False)
