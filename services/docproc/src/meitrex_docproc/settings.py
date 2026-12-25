"""Configuration from the environment, all with the prefix ``DOCPROC_``."""

import tempfile
from pathlib import Path
from typing import Annotated

from pydantic import Field, SecretStr, field_validator
from pydantic_settings import BaseSettings, NoDecode, SettingsConfigDict

from meitrex_docproc.urls import UrlPrefix


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="DOCPROC_", frozen=True)

    token: SecretStr
    # Comma-separated in the environment. NoDecode: not JSON.
    allowed_urls: Annotated[tuple[UrlPrefix, ...], NoDecode]
    max_concurrent: int = Field(default=2, ge=1)
    work_dir: Path = Field(default_factory=lambda: Path(tempfile.gettempdir()) / "meitrex-docproc")
    document_timeout_seconds: float = Field(default=900, gt=0)
    media_timeout_seconds: float = Field(default=7200, gt=0)

    # Not part of the contract.
    require_landlock: bool = Field(default=True, description="Refuse to work where the kernel cannot confine files")
    memory_mb: int | None = Field(default=None, ge=512, description="Memory of one request, else derived")
    output_mb: int = Field(default=1024, ge=16, description="Largest file a child process may write")
    host: str = "0.0.0.0"  # noqa: S104 - the container is the boundary
    port: int = 8080

    @field_validator("token")
    @classmethod
    def _token_is_set(cls, value: SecretStr) -> SecretStr:
        if not value.get_secret_value().strip():
            raise ValueError("DOCPROC_TOKEN must not be empty")
        return value

    @field_validator("allowed_urls", mode="before")
    @classmethod
    def _split(cls, value: object) -> object:
        if not isinstance(value, str):
            return value
        prefixes = tuple(UrlPrefix.parse(part.strip()) for part in value.split(",") if part.strip())
        if not prefixes:
            raise ValueError("DOCPROC_ALLOWED_URLS must name at least one storage address")
        return prefixes
