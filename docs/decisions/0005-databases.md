# 0005: PostgreSQL and an object storage

**Date:** 25 May 2023  
**Status:** Partly replaced: MinIO by [0013](0013-rustfs.md); PostgreSQL kept

## Context

The services needed a place for their data, and one for large files such as slides and videos.

## Decision

- **Only relational databases.** There was no need for another kind, and some of the team knew SQL.
- **PostgreSQL** rather than MySQL. Both would have done; the team preferred PostgreSQL.
- **MinIO** for files. It was open source and proposed by the product owners, and nobody knew a better one.

## Consequences

- PostgreSQL has carried more than was planned: it now also does the full text search, the search by meaning with the extension
  pgvector, the queues for background work and the storage of [events](0010-modular-core.md). No other database was needed.
- Each service used to have its own database. Now there is one, with a schema for each module, see
  [0012](0012-one-postgresql.md).
- Files are still in an object storage and never in the database. Browsers exchange them with the storage directly, through addresses that
  are valid for a short time. The product behind it has changed, see [0013](0013-rustfs.md). Because only the common S3 interface is used,
  an installation can take another one.
