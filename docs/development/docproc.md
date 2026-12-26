# Document processing

`services/docproc` turns uploaded files into what the core can store, search and show: text and pictures of pages, segments
and sound of recordings, PDFs of Office files, and which video segment shows which page. It is a process of its own because
it needs LibreOffice and ffmpeg, and because it opens files that nobody has checked.

The service keeps nothing. It gets presigned addresses, answers with lines of JSON and has no database, no credentials for
the storage and no access to AI models. There is nothing in it worth stealing.

```mermaid
sequenceDiagram
  participant C as core, module ai
  participant D as docproc
  participant S as Object storage
  C->>D: POST /v1/documents with presigned addresses
  D->>S: read the file
  D->>S: write previews
  D-->>C: one line of JSON for each page
  D-->>C: last line: done or error
```

The contract is [section 9 of the design](../design/ai-and-documents.md#_9-docproc-http-contract). Commands for working on
the service are in its [README](../../services/docproc/README.md), its variables in the
[reference](../reference/environment.md#document-processing).

## Parts

| Part of `src/meitrex_docproc` | Task |
|---|---|
| `app.py`, `middleware.py`, `models.py`, `errors.py` | The contract |
| `jobs.py` | One request in work: time limit, heartbeats, and stopping everything when the client leaves |
| `urls.py`, `storage.py` | Allowed addresses, reading and writing objects |
| `documents.py`, `media.py`, `matches.py`, `office.py` | The steps of each endpoint |
| `process.py`, `_launch.py`, `memory.py` | Confined child processes and what they may use |
| `workers/` | Programs that run in them, and the only code that parses a file |

## Confinement

The confinement assumes that a file can take over the program that reads it. `_launch.py` starts each program with

- an empty environment and limits for memory, CPU time, processes and file size,
- **Landlock**: it reads the installed programs and its own job directory. Only LibreOffice may write there, the workers
  write nothing. Other requests and all of `/proc` are out of reach.
- **seccomp**: no sockets except Unix ones, so a file cannot make it call anybody, also where no network policy is in
  force; no signals to other processes, no access to their memory, limits or priority, and nothing shared that outlives it.

If one of them cannot be installed, the program does not start and `/readyz` answers 503. The
[README](../../services/docproc/README.md) says what to do on a kernel without Landlock.

`_launch.py` stays the parent of the program, also of descendants that left its session or lost their parent, and ends them
all with the request. Because no signals are allowed, a worker ends its own children by closing their pipes.

The service itself is process 1 of the container. An init process in front of it would keep `DOCPROC_TOKEN` readable in its
environment. `/work` belongs to root, so that no program can change its permissions.

## Slots, memory and errors

- Recordings and matches never take the last slot, so documents go on while long recordings are in work.
- One request gets an equal part of the container's memory (`memory.py`); a recording divides it among three processes.
- An error that the file causes is not retryable, `TIMEOUT` included: the same file would hold a slot just as long again.
  If the storage is slow, the answer is `SOURCE_UNAVAILABLE`, which core repeats.

## Before you change something

- **An error in the first 5 seconds is an HTTP status**, a later one is the last line of a 200 answer. Clients must handle
  both.
- Hidden slides are not in the PDF, not in the pages and not in the page numbers (`HIDDEN_SLIDES_IGNORED`). Titles are only
  reported if the number of slides and pages agrees.
- `NOTES_IGNORED` exists for PPTX only. Notes of PPT and ODP are left out as well, but not mentioned.
- Pictures are never enlarged, so `maxWidth` is an upper limit. Pages of a PDF are drawn in that width. No picture is higher
  than four times `maxWidth`; a longer page becomes narrower.
- The thresholds in `workers/scenes.py` and the `minInliers` of the contract come from synthetic slides and must be checked
  with real recordings. Raise `VERSION` in `features.py` whenever new features cannot be compared to old ones.

Warnings: `NOTES_IGNORED`, `HIDDEN_SLIDES_IGNORED`, `TITLES_UNREADABLE`, `<n>_PAGES_UNREADABLE`, `FURTHER_PICTURES_IGNORED`,
`VIDEO_UNREADABLE`, `AUDIO_UNREADABLE`; for a page `PAGE_UNREADABLE`, `TEXT_TRUNCATED`.
