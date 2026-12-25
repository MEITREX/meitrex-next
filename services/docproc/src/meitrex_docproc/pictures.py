"""Pictures for the NDJSON lines."""

import base64
import io

import numpy as np
from numpy.typing import NDArray
from PIL import Image

from meitrex_docproc.models import ImageSpec, ImageWhen, Picture, PictureSpec
from meitrex_docproc.vision import WIDTH, compute

#: Height of a picture in widths. Enough for a screenshot of a long page; JPEG and browsers have limits.
TALLEST = 4


def scale_to_fit(width: float, height: float, max_width: int) -> float:
    return min(max_width / width, TALLEST * max_width / height)


def encode_jpeg(image: Image.Image, spec: PictureSpec) -> Picture:
    """The picture at most ``maxWidth`` wide and four times as high. It is never enlarged."""
    scale = scale_to_fit(image.width, image.height, spec.max_width)
    if scale < 1:
        size = max(1, round(image.width * scale)), max(1, round(image.height * scale))
        image = image.resize(size, Image.Resampling.LANCZOS)
    buffer = io.BytesIO()
    image.save(buffer, "JPEG", quality=spec.quality, optimize=True)
    data = base64.b64encode(buffer.getvalue()).decode("ascii")
    return Picture(width=image.width, height=image.height, data=data)


def encode_features(image: Image.Image) -> str:
    pixels: NDArray[np.uint8] = np.asarray(image, dtype=np.uint8)
    return base64.b64encode(compute(pixels)).decode("ascii")


def wants_image(spec: ImageSpec | None, letters: int) -> bool:
    """``letters`` is the number of letters on the page, 0 where there is no text at all."""
    if spec is None or spec.when is ImageWhen.NEVER:
        return False
    return spec.when is ImageWhen.ALWAYS or letters < 20


def widest(thumbnail: PictureSpec | None, image: ImageSpec | None, features: bool) -> int:
    """The width at which one picture serves all wanted outputs."""
    widths = [spec.max_width for spec in (thumbnail, image) if spec is not None]
    if features:
        widths.append(WIDTH)
    return max(widths, default=0)
