# 0018: Python only for document processing

**Date:** December 2026  
**Status:** Accepted

## Context

Two services of the first platform were written in Python: one processed documents and videos, one offered language models and embeddings. Models ran inside them, and the first
one had its own database.

Reading PDF and Office files and taking videos apart needs tools such as LibreOffice and ffmpeg. The good libraries for them are in Python. For everything else,
[one application](0010-modular-core.md) is easier.

## Decision

Python stays in **one small service, `docproc`**, and only for turning files into text, pictures and sound. Everything about models, search and storing results is in the core.

The service handles files that anybody may have uploaded. So it holds nothing worth stealing: no database, no access to the storage, no key for a model. The core gives it an
address that is valid for one file and a short time, and it answers with a stream of results. It stores nothing.

The code is new. The old service had no licence file.

## Consequences

- A prepared file that breaks into the service finds nothing there, and other files are out of reach.
- Every step can be repeated, because all state is in the core.
- Two languages, two sets of tools for developers. The contract between both sides is written down, and both are tested against the same examples.
- Without the service, files can still be uploaded and downloaded. Previews, their text and the search in it are missing.
- Processing works without AI. Models only add descriptions of pictures, transcripts and summaries.

See [the contract](../design/ai-and-documents.md#9-docproc-http-contract).
