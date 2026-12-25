# docproc

Turns uploaded files into what the core application can store, search and show: text and pictures of pages, segments
and sound of recordings, PDFs of Office files, and which video segment shows which page.

The service keeps nothing. It gets presigned URLs, answers with lines of JSON and has no database, no storage
credentials and no access to AI models. The files are untrusted, so there is nothing here worth stealing.

How it is built, and what to know before changing it: [docs/development/docproc.md](../../docs/development/docproc.md). The
HTTP contract is section 9 of [`docs/design/ai-and-documents.md`](../../docs/design/ai-and-documents.md). The Kotlin client is
written against it, so change both together. `contract/*.ndjson` holds real answers for the tests of the client.

## Work on it

Needs Python 3.13 or newer and [uv](https://docs.astral.sh/uv/).

```bash
uv sync
uv run ruff check . && uv run ruff format --check . && uv run pyright
uv run pytest -n 4
```

Tests that need LibreOffice or ffmpeg are skipped if these are missing. The image has both, and CI runs the tests there:

```bash
docker build --target test -t meitrex-docproc:test .
docker run --rm --read-only --tmpfs /tmp:mode=1777 --mount type=volume,dst=/work meitrex-docproc:test
docker build -t meitrex-docproc .
```

A writable `/tmp` belongs to it, as in the deployments: LibreOffice behaves differently without one.

Tests build their files themselves (`tests/files.py`); do not add files of unknown origin. After a change of the contract,
write the examples again:

```bash
docker run --rm -u "$(id -u)" -e TMPDIR=/tmp -e UPDATE_CONTRACT=1 -v "$PWD/contract:/app/contract" \
  meitrex-docproc:test pytest -p no:cacheprovider tests/test_contract.py
```

Start it locally:

```bash
DOCPROC_TOKEN=dev DOCPROC_ALLOWED_URLS=http://localhost:9000/ uv run python -m meitrex_docproc
```

## Configuration

| Variable | Default | Meaning |
|---|---|---|
| `DOCPROC_TOKEN` | required | Bearer token for all paths but `/healthz`, `/readyz` and `/metrics` |
| `DOCPROC_ALLOWED_URLS` | required | Comma-separated prefixes of storage URLs, for example `http://rustfs:9000/meitrex/` |
| `DOCPROC_MAX_CONCURRENT` | `2` | Requests in work at once; more get `BUSY`. Recordings and matches leave one slot free for documents, unless there is only one |
| `DOCPROC_WORK_DIR` | `/work` in the image | Temporary files. Emptied at the start, so no two instances may share it |
| `DOCPROC_DOCUMENT_TIMEOUT_SECONDS` | `900` | For documents and conversions |
| `DOCPROC_MEDIA_TIMEOUT_SECONDS` | `7200` | For recordings and matches |
| `DOCPROC_MEMORY_MB` | from the container | Memory of one request: (limit of the container − 768) ÷ `DOCPROC_MAX_CONCURRENT`, at least 512 and at most 3072. If you set it, keep the sum below the limit |
| `DOCPROC_REQUIRE_LANDLOCK` | `true` | `false`: also work where the kernel lacks Landlock, see below |
| `DOCPROC_OUTPUT_MB` | `1024` | Largest file a child process may write |
| `DOCPROC_HOST`, `DOCPROC_PORT` | `0.0.0.0`, `8080` | |

`/work` must have room for the largest source file times `DOCPROC_MAX_CONCURRENT`. The container needs no capabilities
and no writable root file system. In Kubernetes an `emptyDir` for `/work` needs `fsGroup: 10001`:

```bash
docker run --read-only --cap-drop ALL --security-opt no-new-privileges \
  --mount type=volume,dst=/work -e DOCPROC_TOKEN -e DOCPROC_ALLOWED_URLS -p 8080:8080 meitrex-docproc
```

### Kernels without Landlock

The programs that read files are confined with [Landlock](https://docs.kernel.org/userspace-api/landlock.html), so that a
file that takes one over reaches neither the files of other requests nor other processes. It needs Linux 5.13 or newer with
Landlock switched on (`landlock` in `/sys/kernel/security/lsm`) and a container runtime that lets its system calls through.
Where it is missing, for example on older Kubernetes nodes and in some virtual machines for containers on a desktop, the
service logs `landlock_missing`, processes nothing, and `/readyz` answers 503.

Better than switching this off is a newer kernel. For a trial, or if all files come from people you trust, set
`DOCPROC_REQUIRE_LANDLOCK=false`. All other limits stay in force, and requests are then processed one at a time, so that no
other file is there to be reached. Where Landlock exists it is used in any case.

## Borrowed work

`process.py` and `office.py` contain code ported from [MPA-Corpus](https://github.com/mpa-stuttgart/mpa-corpus-tool)
(Apache-2.0, Copyright 2026 The MPA-Corpus contributors). Licence and notice are in `licenses/mpa-corpus-tool` and in the
image. LibreOffice (MPL-2.0), ffmpeg (GPL-2.0-or-later as built by Debian) and the fonts are unchanged Debian packages.
