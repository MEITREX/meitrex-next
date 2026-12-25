"""A picture as a document with one page."""

from collections.abc import Mapping
from typing import Any

from PIL import Image, ImageOps, UnidentifiedImageError

from meitrex_docproc.errors import DocprocError, ErrorCode
from meitrex_docproc.models import DocumentRequest, Opened, Page
from meitrex_docproc.pictures import encode_features, encode_jpeg, wants_image
from meitrex_docproc.workers.output import Output

_FORMATS = ("PNG", "JPEG", "GIF", "BMP", "TIFF", "WEBP")
_MAX_PIXELS = 100_000_000


def run(parameters: Mapping[str, Any], output: Output) -> list[str]:
    request = DocumentRequest.model_validate({"source": {"url": ""}, **parameters["request"]})
    Image.MAX_IMAGE_PIXELS = _MAX_PIXELS
    try:
        with Image.open(parameters["source"], formats=_FORMATS) as image:
            if image.width * image.height > _MAX_PIXELS:
                raise DocprocError(ErrorCode.TOO_LARGE, "The picture has more than 100 million pixels.")
            frames = getattr(image, "n_frames", 1)
            picture = _on_white(ImageOps.exif_transpose(image))
    except Image.DecompressionBombError as exc:
        raise DocprocError(ErrorCode.TOO_LARGE, "The picture has more than 100 million pixels.") from exc
    except (UnidentifiedImageError, OSError, ValueError, SyntaxError, EOFError) as exc:
        raise DocprocError(ErrorCode.CORRUPT, "The picture is damaged.") from exc

    output.send(Opened(page_count=1))
    output.send(
        Page(
            index=0,
            width=picture.width,
            height=picture.height,
            text="",
            thumbnail=encode_jpeg(picture, request.thumbnail) if request.thumbnail else None,
            image=encode_jpeg(picture, request.image)
            if request.image and wants_image(request.image, letters=0)
            else None,
            features=encode_features(picture) if request.features else None,
        )
    )
    return ["FURTHER_PICTURES_IGNORED"] if frames > 1 else []


def _on_white(image: Image.Image) -> Image.Image:
    if image.has_transparency_data:
        layer = image.convert("RGBA")
        background = Image.new("RGBA", layer.size, "white")
        background.alpha_composite(layer)
        return background.convert("RGB")
    return image.convert("RGB")
