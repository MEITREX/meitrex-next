"""The NDJSON examples in ``contract/``, which the Kotlin client is tested with.

They are answers of this service. The test compares their structure with fresh answers; UPDATE_CONTRACT=1 writes them.
"""

import json
import os
from pathlib import Path
from typing import Any

import pytest

from conftest import Service, Storage
from files import ffmpeg, pdf, picture, pptx, recorded, slide, sound
from meitrex_docproc.pictures import encode_features

FOLDER = Path(__file__).parent.parent / "contract"
SMALL = {"maxWidth": 32, "quality": 30}


def shape(value: Any) -> Any:
    """Names and types, but no values: they differ with versions of fonts and codecs."""
    if isinstance(value, dict):
        return {name: shape(part) for name, part in value.items()}
    if isinstance(value, list):
        return [shape(part) for part in value]
    return "number" if isinstance(value, int | float) and not isinstance(value, bool) else type(value).__name__


def compare(name: str, lines: list[dict[str, Any]]) -> None:
    file = FOLDER / f"{name}.ndjson"
    # Sound and segments are made at the same time and come in any order.
    order = {"meta": 0, "audio": 1, "segment": 2, "page": 2, "match": 2, "done": 3, "error": 3}
    lines = sorted(lines, key=lambda line: (order[line["type"]], str(line.get("leftId", "")), line.get("index", 0)))
    if os.environ.get("UPDATE_CONTRACT"):
        for line in lines:
            if "seconds" in line:
                line["seconds"] = 1.5
        if len(lines) > 1:
            lines.insert(1, {"type": "heartbeat"})
        file.write_text("".join(json.dumps(line, ensure_ascii=False) + "\n" for line in lines), encoding="utf-8")
        return
    examples = [json.loads(line) for line in file.read_text(encoding="utf-8").splitlines()]
    assert [shape(line) for line in examples if line["type"] != "heartbeat"] == [shape(line) for line in lines]


@pytest.mark.office
def test_document(service: Service, storage: Storage) -> None:
    content = pptx([("Hash tables", "Buckets, chains and the load factor"), ("", "7")], notes="for me")
    image = {"when": "NO_TEXT", **SMALL}
    source = {"url": storage.put("contract.pptx", content)}
    compare("document", service.lines("/v1/documents", {"source": source, "thumbnail": SMALL, "image": image}))


def test_document_error(service: Service, storage: Storage) -> None:
    source = {"url": storage.put("contract.pdf", pdf(["a"], password="b"))}
    compare("document-error", [service.client.post("/v1/documents", json={"source": source}).json()])


@pytest.mark.media
def test_media(service: Service, storage: Storage, tmp_path: Path) -> None:
    for n in range(2):
        (tmp_path / f"{n}.png").write_bytes(picture(slide(n, (320, 180)), "PNG"))
    (tmp_path / "sound").write_bytes(sound((6, 0.3), (6, 0.0)))
    ffmpeg(
        "-framerate", "1/6", "-i", str(tmp_path / "%d.png"),
        "-f", "s16le", "-ar", "16000", "-ac", "1", "-i", str(tmp_path / "sound"),
        "-r", "5", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", "-t", "12", str(tmp_path / "video.mp4"),
    )  # fmt: skip
    frames = {"sampleSeconds": 1, "minSegmentSeconds": 3, "maxSegmentSeconds": 300}
    body = {
        "source": {"url": storage.put("contract.mp4", (tmp_path / "video.mp4").read_bytes())},
        "frames": frames,
        "thumbnail": SMALL,
        "image": {"when": "ALWAYS", **SMALL},
        "audio": {"maxChunkSeconds": 7, "silenceDb": -40},
    }
    compare("media", service.lines("/v1/media", body))


def test_matches(service: Service) -> None:
    left = [{"id": f"segment-{n}", "features": encode_features(recorded(slide(n), n))} for n in range(2)]
    right = [{"id": f"page-{n}", "features": encode_features(slide(n))} for n in range(2)]
    compare("matches", service.lines("/v1/matches", {"left": left, "right": right, "minInliers": 25}))
