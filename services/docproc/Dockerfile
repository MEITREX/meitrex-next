# --- programs from Debian, shared by the tests and the service ---
FROM python:3.14-slim-trixie AS base
# LibreOffice without GUI, with formulas (math); fonts with the metrics of Arial, Times, Calibri and Cambria, so that
# slides keep their layout.
RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        ffmpeg \
        fonts-crosextra-caladea fonts-crosextra-carlito fonts-dejavu-core fonts-liberation fonts-noto-core \
        libreoffice-calc-nogui libreoffice-impress-nogui libreoffice-math-nogui libreoffice-writer-nogui \
    && rm -rf /var/lib/apt/lists/* \
    && fc-cache -f \
    && useradd --uid 10001 --user-group --no-create-home --home-dir /nonexistent docproc \
    && install -d -o root -g docproc -m 1770 /work
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1

# --- Python packages ---
FROM python:3.14-slim-trixie AS packages
COPY --from=ghcr.io/astral-sh/uv:0.14.0 /uv /bin/
ENV UV_COMPILE_BYTECODE=1 UV_LINK_MODE=copy UV_PYTHON_DOWNLOADS=never UV_PROJECT_ENVIRONMENT=/opt/venv
WORKDIR /build
COPY pyproject.toml uv.lock ./
RUN uv sync --no-cache --frozen --no-dev --no-install-project
COPY README.md ./
COPY src ./src
RUN uv sync --no-cache --frozen --no-dev --no-editable

# --- docker build --target test ---
FROM base AS test
COPY --from=ghcr.io/astral-sh/uv:0.14.0 /uv /bin/
ENV UV_LINK_MODE=copy UV_PYTHON_DOWNLOADS=never UV_PROJECT_ENVIRONMENT=/opt/venv PATH=/opt/venv/bin:$PATH TMPDIR=/work
WORKDIR /app
COPY pyproject.toml uv.lock ./
RUN uv sync --no-cache --frozen --no-install-project
COPY . .
RUN uv sync --no-cache --frozen
USER docproc
CMD ["pytest", "-n", "4", "-p", "no:cacheprovider"]

# --- the service ---
FROM base AS service
COPY --from=packages /opt/venv /opt/venv
COPY licenses /usr/share/doc/meitrex-docproc/licenses
ENV PATH=/opt/venv/bin:$PATH DOCPROC_WORK_DIR=/work
USER docproc
WORKDIR /work
EXPOSE 8080
# No init process: it would keep the token in its environment for all to read, and nothing is left over to be reaped.
CMD ["python", "-m", "meitrex_docproc"]
