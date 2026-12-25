"""Visual features of a picture, for finding the page a video frame shows."""

from dataclasses import dataclass

import cv2
import numpy as np
from numpy.typing import NDArray

from meitrex_docproc.features import HEADER, VERSION, check

#: Pictures are brought to this width, so that features do not depend on the size of thumbnails.
WIDTH = 1280
_MAX_POINTS = 1000

#: A match must be this much better than the second best to count (Lowe's ratio test).
_RATIO = 0.75
_REPROJECTION_PIXELS = 5.0


@dataclass(frozen=True)
class Features:
    width: int
    height: int
    points: NDArray[np.float32]
    descriptors: NDArray[np.uint8]


def compute(rgb: NDArray[np.uint8]) -> bytes:
    height, width = rgb.shape[:2]
    # A very tall picture is cut: the version of the format has 16 bits per side, and ORB needs memory per pixel.
    target_height = max(1, min(round(height * WIDTH / width), 4 * WIDTH))
    interpolation = cv2.INTER_AREA if width > WIDTH else cv2.INTER_LINEAR
    gray = cv2.cvtColor(rgb, cv2.COLOR_RGB2GRAY)
    if (width, height) != (WIDTH, target_height):
        gray = cv2.resize(gray, (WIDTH, target_height), interpolation=interpolation)
    keypoints, descriptors = cv2.ORB.create(nfeatures=_MAX_POINTS).detectAndCompute(gray, None)
    count = min(len(keypoints), _MAX_POINTS)
    header = HEADER.pack(VERSION, WIDTH, target_height, count)
    if count == 0:
        return header
    points = np.array([point.pt for point in keypoints[:count]], dtype=np.float64)
    fractions = np.clip(np.rint(points / (WIDTH, target_height) * 65535), 0, 65535).astype("<u2")
    return header + fractions.tobytes() + np.asarray(descriptors[:count], dtype=np.uint8).tobytes()


def parse(data: bytes) -> Features:
    count = check(data)
    _, width, height, _ = HEADER.unpack_from(data)
    fractions = np.frombuffer(data, dtype="<u2", count=2 * count, offset=HEADER.size).reshape(-1, 2)
    points = (fractions.astype(np.float64) / 65535 * (width, height)).astype(np.float32)
    descriptors = np.frombuffer(data, dtype=np.uint8, offset=HEADER.size + 4 * count).reshape(-1, 32)
    return Features(width, height, points, descriptors)


def count_inliers(left: Features, right: Features) -> int:
    """How many points of ``left`` lie where one plausible perspective view of ``right`` would put them."""
    if len(left.points) < 4 or len(right.points) < 4:
        return 0
    best: dict[int, tuple[float, int]] = {}
    for pair in cv2.BFMatcher(cv2.NORM_HAMMING).knnMatch(left.descriptors, right.descriptors, k=2):
        if len(pair) == 2 and pair[0].distance < _RATIO * pair[1].distance:
            # Each point of the page counts once, else repeated shapes such as bullets add up.
            known = best.get(pair[0].trainIdx)
            if known is None or pair[0].distance < known[0]:
                best[pair[0].trainIdx] = (pair[0].distance, pair[0].queryIdx)
    if len(best) < 4:
        return 0
    from_points = right.points[list(best)]
    to_points = left.points[[query for _, query in best.values()]]
    view, mask = cv2.findHomography(from_points, to_points, cv2.RANSAC, _REPROJECTION_PIXELS)
    # The stubs do not say that there may be no solution.
    if view is None or not _plausible(np.asarray(view, dtype=np.float64), left, right):  # pyright: ignore[reportUnnecessaryComparison]
        return 0
    return int(np.count_nonzero(mask))


def _plausible(view: NDArray[np.float64], left: Features, right: Features) -> bool:
    """A page in a video is neither mirrored nor folded, and neither tiny nor many times the picture."""
    w, h = right.width, right.height
    corners = np.array([[0, 0, 1], [w, 0, 1], [w, h, 1], [0, h, 1]], dtype=np.float64) @ view.T
    if np.any(corners[:, 2] <= 1e-9):
        return False
    outline = (corners[:, :2] / corners[:, 2:]).astype(np.float32)
    if not cv2.isContourConvex(outline):
        return False
    area = cv2.contourArea(outline, oriented=True)
    # Clockwise on screen, as the corners above; mirrored pictures give the other sign.
    return 0.02 < area / (left.width * left.height) < 25
