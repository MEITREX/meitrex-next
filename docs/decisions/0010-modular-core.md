# 0010: One modular core instead of microservices

**Date:** December 2026  
**Status:** Accepted

## Context

The first platform ran twelve Java services, each with a database, a Dapr process beside it for messages, and a gateway that joined them. Creating a
quiz touched two services and the gateway. Each operation across services could stop halfway. A developer had to start many programs to try a small change.

The load of a university course does not call for scaling each part on its own.

## Decision

The backend is **one application made of modules**, checked by Spring Modulith.

- A module is a feature area with its own package and database schema. It may only know the interfaces and events of other modules.
- Modules call each other through interfaces if they need an answer, and react to events otherwise.
- Events are stored in the database together with the change that caused them, and delivered afterwards. A listener that fails is called again
  for about a day. No message broker is needed.
- Separate programs exist only where they must: [document processing](0018-python-document-processing.md) needs LibreOffice and ffmpeg, and code
  of students must not run near the core.

## Consequences

- What belongs together is one transaction. Calls between modules need no network.
- One program to start, to watch and to update.
- A listener can be called twice and has to recognise that.
- **While programming exercises are on, there is exactly one instance of the core**, because the volume with the git repositories belongs to one instance. An
  update interrupts the platform for as long as the start takes. Without programming exercises several instances are possible.
- The borders hold only as long as they are checked. A test fails if a module uses the inside of another one.

The rules are in the [backend guide](../development/backend.md).
