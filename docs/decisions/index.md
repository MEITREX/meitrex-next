# Decisions

Why MEITREX is built the way it is. Each record names the situation, the decision and what follows from it. The most recent ones describe the modernisation of December
2026, the others come from the years before it.

## Before the modernisation

These records are summaries of the original ones in the [old wiki](https://github.com/MEITREX/wiki), with what became of them.

| No. | Decision | Date | Status |
|---|---|---|---|
| [0001](0001-frontend-technologies.md) | TypeScript, React and Next.js | May 2023 | Partly replaced: Next.js by [0021](0021-single-page-application.md), the rest kept |
| [0002](0002-content-service.md) | Everything about contents in one place | 8 May 2023 | Kept, as a module instead of a service |
| [0003](0003-frontend-testing.md) | Testing the frontend mainly by hand | 17 May 2023 | Kept for the look of pages; behaviour is also checked through the API |
| [0004](0004-backend-technologies.md) | Java, Spring Boot, Dapr, Keycloak and GraphQL | 23 May 2023 | Partly replaced: Dapr by [0010](0010-modular-core.md), Java by [0011](0011-kotlin-spring-java.md); Spring Boot, Keycloak and GraphQL kept |
| [0005](0005-databases.md) | PostgreSQL and an object storage | 25 May 2023 | Partly replaced: MinIO by [0013](0013-rustfs.md); PostgreSQL kept |
| [0006](0006-gamification-service.md) | All game elements in one service | 11 May 2025 | Kept, as a module instead of a service |
| [0007](0007-notification-service.md) | Events create notifications | 14 May 2025 | Kept, as a module instead of a service |
| [0008](0008-user-settings.md) | Settings of users in one place | 14 May 2025 | Kept for preferences of users; settings of administrators follow [0023](0023-settings-levels.md) |

## The modernisation

| No. | Decision | Date | Status |
|---|---|---|---|
| [0009](0009-new-start.md) | A new start without migration of data | December 2026 | Accepted |
| [0010](0010-modular-core.md) | One modular core instead of microservices | December 2026 | Accepted |
| [0011](0011-kotlin-spring-java.md) | Kotlin, Spring Boot 4 and Java 25 | December 2026 | Accepted |
| [0012](0012-one-postgresql.md) | One PostgreSQL with a schema per module | December 2026 | Accepted |
| [0013](0013-rustfs.md) | RustFS instead of MinIO | December 2026 | Accepted |
| [0014](0014-own-git-server.md) | Own git server and automatic grading | December 2026 | Accepted |
| [0015](0015-eduide.md) | EduIDE as an option of the deployment | December 2026 | Accepted |
| [0016](0016-no-tutor-management-system.md) | No connection to the Tutor Management System | December 2026 | Accepted |
| [0017](0017-model-access.md) | One interface for all AI models | December 2026 | Accepted |
| [0018](0018-python-document-processing.md) | Python only for document processing | December 2026 | Accepted |
| [0019](0019-checked-citations.md) | Citations that are checked | December 2026 | Accepted |
| [0020](0020-office-files.md) | Office files shown in the browser without conversion | December 2026 | Accepted |
| [0021](0021-single-page-application.md) | A single-page application with Vite instead of Next.js | December 2026 | Accepted |
| [0022](0022-design-direction.md) | Design direction D: the known MEITREX, cleaned up | December 2026 | Accepted for now |
| [0023](0023-settings-levels.md) | Settings on three levels | December 2026 | Accepted |
| [0024](0024-last-administrator.md) | The last administrator of a course can't leave | December 2026 | Accepted |
| [0025](0025-anonymous-posts.md) | Anonymous forum posts earn no points | December 2026 | Accepted |
| [0026](0026-tutor-rights.md) | Tutors grade submissions and see members | December 2026 | Accepted |

## Adding a record

Write one when a decision is hard to reverse, affects several parts, or will make somebody ask "why?".

1. Take the next number and copy the structure of an existing record. 150 to 400 words are enough.
2. Give the reasons that counted, and the drawbacks that were accepted.
3. Add it to the table above and to `docs/.vitepress/sidebar/decisions.ts`.

Records are not rewritten when things change. A new one replaces them, and the old one gets a status with a link.
