# 0011: Kotlin, Spring Boot 4 and Java 25

**Date:** December 2026  
**Status:** Accepted

## Context

The services were written in Java with Spring Boot, with Lombok and a mapping library to avoid repetition. When they became
[one application](0010-modular-core.md), all of this code had to be touched anyway.

## Decision

The core is written in **Kotlin** and runs on **Java 25** with **Spring Boot 4**.

- Spring stays, because its parts are in use everywhere: GraphQL, database access, security, and Modulith for the borders between modules.
- Kotlin has in the language what libraries were needed for in Java: classes for data, optional values that the compiler checks, functions that
  extend a type. So there is no Lombok, no mapping library and no `Optional`.
- Long tasks that mostly wait, such as an answer of the tutor or a call to a model, run on virtual threads of Java.

The build agent, a separate program, is written in Kotlin as well.

## Consequences

- The code is shorter. Conversions between database, interface and events are ordinary functions one can jump to.
- People who know Java can read it quickly, but have to learn the habits of the language. The [backend guide](../development/backend.md) says which ones the
  project uses.
- Both languages use the same libraries. Some of them, such as the client for AI models, still bring an older version of a library that
  Spring also uses. Both versions are included.
- Java 25 has long-term support. The versions in use are in the
  [version catalogue](../../backend/gradle/libs.versions.toml).
