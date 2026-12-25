# 0012: One PostgreSQL with a schema per module

**Date:** December 2026  
**Status:** Accepted

## Context

Each service had its own PostgreSQL database. The search by meaning needs a place for vectors, and background work needs a queue. For both there are special
systems.

## Decision

There is **one PostgreSQL database**. Each module has its own schema in it and never touches the schema of another one. References across
modules are ids without a foreign key.

The same database also does:

- **the search by meaning**, with the extension pgvector. There is no index for vectors: comparing all 100,000 vectors of a test took 21
  milliseconds. Without an index the length of the vectors is not fixed, so the model can be changed.
- **the full text search**
- **queues**, for example for processing files and evaluating UML diagrams. One table and one query are enough.
- **events**, see [0010](0010-modular-core.md)

## Consequences

- One system to run, to watch and to back up.
- The database needs the extensions `vector` and `pg_trgm`. An operator who brings a database has to install the first one.
- Changes in one module and the events they cause are stored together or not at all.
- Without foreign keys, each module has to clean up after itself when something is deleted elsewhere. What it does is listed under
  [Deleted data](../concepts/deletion.md).
- A database that can't cope any more slows everything down at once. The measurement and its limits are in the
  [design document](../design/ai-and-documents.md#_5-4-measurement-behind-no-vector-index).
