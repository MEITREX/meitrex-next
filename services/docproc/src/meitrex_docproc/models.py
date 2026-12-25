"""Requests and NDJSON lines of the contract. JSON is camelCase, unknown request fields are ignored."""

from enum import StrEnum
from typing import Annotated, Any, Literal, Self

from pydantic import BaseModel, ConfigDict, Field, SerializerFunctionWrapHandler, model_serializer
from pydantic.alias_generators import to_camel

from meitrex_docproc.errors import DocprocError, ErrorCode

MIB = 1024 * 1024


class Model(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, validate_by_name=True, frozen=True)


# --- requests -------------------------------------------------------------------------------------------------------


class Source(Model):
    url: str
    # Only informative: the type is decided from the content.
    file_name: str | None = None
    content_type: str | None = None


class Output(Model):
    url: str


class PictureSpec(Model):
    max_width: int = Field(ge=16, le=4096)
    quality: int = Field(default=80, ge=1, le=95)


class ImageWhen(StrEnum):
    NEVER = "NEVER"
    NO_TEXT = "NO_TEXT"
    ALWAYS = "ALWAYS"


class ImageSpec(PictureSpec):
    when: ImageWhen = ImageWhen.NEVER


class DocumentLimits(Model):
    max_bytes: int = Field(default=200 * MIB, ge=1)
    max_pages: int = Field(default=1000, ge=1)


class DocumentRequest(Model):
    source: Source
    pdf_output: Output | None = None
    thumbnail: PictureSpec | None = None
    image: ImageSpec | None = None
    features: bool = False
    limits: DocumentLimits = DocumentLimits()


class FrameSpec(Model):
    sample_seconds: float = Field(default=2, ge=0.1, le=60)
    min_segment_seconds: float = Field(default=15, ge=0)
    max_segment_seconds: float = Field(default=300, ge=1)


class AudioSpec(Model):
    max_chunk_seconds: float = Field(default=600, ge=5, le=3600)
    silence_db: float = Field(default=-40, ge=-120, le=0)


class MediaLimits(Model):
    max_bytes: int = Field(default=4096 * MIB, ge=1)
    max_seconds: float = Field(default=21600, gt=0)


class MediaRequest(Model):
    source: Source
    frames: FrameSpec | None = None
    thumbnail: PictureSpec | None = None
    image: ImageSpec | None = None
    features: bool = False
    audio: AudioSpec | None = None
    limits: MediaLimits = MediaLimits()


class ConversionLimits(Model):
    max_bytes: int = Field(default=200 * MIB, ge=1)


class ConversionRequest(Model):
    source: Source
    pdf_output: Output
    limits: ConversionLimits = ConversionLimits()


class MatchItem(Model):
    id: str
    features: str


class MatchRequest(Model):
    left: list[MatchItem]
    right: list[MatchItem]
    min_inliers: int = Field(default=25, ge=4)


# --- answers --------------------------------------------------------------------------------------------------------


class Picture(Model):
    content_type: Literal["image/jpeg"] = "image/jpeg"
    width: int
    height: int
    data: str


class DocumentMeta(Model):
    type: Literal["meta"] = "meta"
    kind: Literal["DOCUMENT"] = "DOCUMENT"
    page_count: int
    converted: bool
    pdf_bytes: int | None


class Page(Model):
    type: Literal["page"] = "page"
    index: int
    width: float
    height: float
    text: str
    title: str | None = None
    thumbnail: Picture | None
    image: Picture | None
    features: str | None
    warnings: list[str] = []


class DocumentDone(Model):
    type: Literal["done"] = "done"
    pages: int
    seconds: float
    warnings: list[str]


class MediaMeta(Model):
    type: Literal["meta"] = "meta"
    kind: Literal["VIDEO", "AUDIO"]
    duration_seconds: float
    has_video: bool
    has_audio: bool


class AudioChunk(Model):
    type: Literal["audio"] = "audio"
    index: int
    start_seconds: float
    end_seconds: float
    silent: bool
    content_type: Literal["audio/ogg"] | None = None
    data: str | None = None

    @model_serializer(mode="wrap")
    def _without_data_if_silent(self, handler: SerializerFunctionWrapHandler) -> dict[str, Any]:
        return {key: value for key, value in handler(self).items() if value is not None}


class Segment(Model):
    type: Literal["segment"] = "segment"
    index: int
    start_seconds: float
    end_seconds: float
    thumbnail: Picture | None
    image: Picture | None
    features: str | None


class MediaDone(Model):
    type: Literal["done"] = "done"
    segments: int
    audio_chunks: int
    seconds: float
    warnings: list[str]


class Match(Model):
    type: Literal["match"] = "match"
    left_id: str
    right_id: str
    inliers: int


class MatchDone(Model):
    type: Literal["done"] = "done"
    matches: int
    seconds: float
    warnings: list[str]


class Heartbeat(Model):
    type: Literal["heartbeat"] = "heartbeat"


class ConversionResult(Model):
    page_count: int
    bytes: int


class ErrorLine(Model):
    type: Literal["error"] = "error"
    code: ErrorCode
    message: str
    retryable: bool

    @classmethod
    def of(cls, error: DocprocError) -> Self:
        return cls(code=error.code, message=error.message, retryable=error.code.retryable)


Line = (
    DocumentMeta
    | Page
    | DocumentDone
    | MediaMeta
    | AudioChunk
    | Segment
    | MediaDone
    | Match
    | MatchDone
    | Heartbeat
    | ErrorLine
)


# --- what the child processes report to the service -----------------------------------------------------------------


class Inspected(Model):
    """What a document is, decided from its content."""

    type: Literal["inspected"] = "inspected"
    kind: Literal["PDF", "IMAGE", "OFFICE"]
    extension: str = ""
    import_filter: str = ""
    export_filter: str = ""
    titles: list[str | None] | None = None
    warnings: list[str] = []


class Opened(Model):
    type: Literal["opened"] = "opened"
    page_count: int


class Failure(Model):
    type: Literal["failure"] = "failure"
    code: ErrorCode
    message: str
    #: Only for the log: where it happened, if nobody had thought of it.
    detail: str = ""


class Finished(Model):
    """The last line of every child: without it the child died on the way."""

    type: Literal["finished"] = "finished"
    warnings: list[str] = []


WorkerLine = Annotated[
    Inspected | Opened | Page | MediaMeta | AudioChunk | Segment | Match | Failure | Finished,
    Field(discriminator="type"),
]
