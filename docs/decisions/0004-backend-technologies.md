# 0004: Java, Spring Boot, Dapr, Keycloak and GraphQL

**Date:** 23 May 2023  
**Status:** Partly replaced: Dapr by [0010](0010-modular-core.md), Java by [0011](0011-kotlin-spring-java.md); Spring Boot, Keycloak and GraphQL kept

## Context

The first platform was planned as a set of services. The project leaders had set three of its building blocks; the developers chose the others.

## Decision

- **Java**, because it suits backend development and everybody in the team had used it.
- **Spring Boot**, established and well known, and the only Java framework the team partly knew.
- **Dapr** for communication between the services, set by the project leaders.
- **Keycloak** for users and sign-in, set by the project leaders.
- **GraphQL** for the interface, set by the project leaders.

## Consequences

| Then | Now |
|---|---|
| Java | Kotlin on the same platform, see [0011](0011-kotlin-spring-java.md) |
| Spring Boot | Kept, in version 4 |
| Dapr | No longer needed, because there is one application, see [0010](0010-modular-core.md) |
| Keycloak | Kept. An installation can use its own |
| GraphQL | Kept. The schema stayed compatible except for features that were removed |

A gateway used to join the interfaces of the services into one GraphQL schema. It also checked who is signed in. The core does both itself now. The
schema is still divided into one folder for each area.
