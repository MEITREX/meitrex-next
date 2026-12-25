# 0013: RustFS instead of MinIO

**Date:** December 2026  
**Status:** Accepted

## Context

Slides, videos, submissions and pictures are stored in an object storage. The first platform used MinIO, see
[0005](0005-databases.md). Every installation needs such a storage, so the chart and the Docker Compose file bring one along.

MEITREX uses few functions of it: storing and reading files, and addresses that let a browser upload or download one file for a
short time.

## Decision

The platform is delivered with **RustFS** (Apache 2.0 licence). The core uses only the common S3 interface and nothing that is special to one product.

The first platform was told about new files by the storage, which had to be configured for that. Now the browser tells the core that an upload is finished,
and the core checks the file. A task looks for uploads that were never confirmed.

## Consequences

- There is nothing to set up in the storage. The core creates its buckets and checks each upload itself.
- An operator can use another storage with an S3 interface instead. The
  [installation guide](../operations/kubernetes.md#your-own-postgresql-s3-or-keycloak) says what it has to offer.
- The storage needs a host name of its own, because browsers talk to it directly.
- The bundled storage is one instance on one volume. Whoever needs more reliability brings their own.

A comparison with other products was not recorded.
