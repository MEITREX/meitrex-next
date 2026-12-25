"""Finds for each video segment the page it shows."""

import base64
import os
from collections.abc import Mapping
from concurrent.futures import ThreadPoolExecutor
from typing import Any

import cv2

from meitrex_docproc.models import Match, MatchItem, MatchRequest
from meitrex_docproc.vision import Features, count_inliers, parse
from meitrex_docproc.workers.output import Output


def run(parameters: Mapping[str, Any], output: Output) -> list[str]:
    request = MatchRequest.model_validate(parameters)
    # One thread per segment uses the cores better than threads inside each small comparison.
    cv2.setNumThreads(1)
    pages = [(item.id, _features(item)) for item in request.right]

    def compare(segment: MatchItem) -> None:
        features = _features(segment)
        scores = [(count_inliers(features, page), identifier) for identifier, page in pages]
        inliers, identifier = max(scores, key=lambda score: score[0], default=(0, ""))
        if inliers >= request.min_inliers:
            output.send(Match(left_id=segment.id, right_id=identifier, inliers=inliers))

    with ThreadPoolExecutor(max_workers=min(4, os.process_cpu_count() or 1)) as threads:
        for _ in threads.map(compare, request.left):
            pass
    return []


def _features(item: MatchItem) -> Features:
    return parse(base64.b64decode(item.features))
