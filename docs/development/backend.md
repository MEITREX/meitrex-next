# Backend guide

One Spring Boot application made of modules. Kotlin 2.4, Java 25, Spring Boot 4.2, Spring GraphQL, Hibernate 7,
Postgres 18 with pgvector.

| Gradle project | Holds |
|---|---|
| `:schema` | The GraphQL schema, one folder per module, and the DTOs generated from it (`...generated.dto`) |
| `:contracts` | What modules may know of each other: `XxxApi` interfaces, domain events, `LoggedInUser` |
| `:platform` | Security, errors, settings, object storage, events, pagination |
| `:modules:<name>` | One feature area: package `de.unistuttgart.iste.meitrex.<name>`, database schema `<name>` |
| `:testing` | `@ModuleTest`, test users, DDL generator |
| `:app` | Main class, configuration, tests over all modules |
| `:build-agent` | Separate process that runs student builds |

## Rules

1. **Modules depend on `:schema`, `:contracts` and `:platform` only**, never on each other. Call another module through
   its `XxxApi`, react to it through events.
2. **The GraphQL schema is a public contract.** The frontend relies on it. Add fields, don't change or remove them. A field
   marked `@skipcodegen` is not in the DTO; the module whose schema folder declares it resolves it, with `@BatchMapping`
   wherever a list can contain the parent.
3. **Every query and mutation checks access** with `currentUser.requireAccessToCourse(...)`,
   `requireAccessToCourses(...)` or `requireGlobalPermission(...)` from `platform.security`, or filters by the current
   user. Controllers take `@ContextValue currentUser: LoggedInUser`. Functions in `XxxApi` do not check; callers do.
4. **Events:** publish with `DomainEvents.publish`, listen with `@ApplicationModuleListener`. A listener runs after commit,
   in its own transaction, and may run twice, so it must be idempotent. If the caller needs the effect in its own answer
   or transaction, call an API instead. A listener that throws is called again with growing waits for about a day
   (`meitrex.events.*`); after that its row in `platform.event_publication` stays with the status `ABANDONED`.
5. **Entities** are `XxxEntity`, `@Table(schema = "<module>")`, ordinary classes (not data classes), implement `WithId`.
   No foreign keys across modules. Lazy associations; no open session in view, so map to DTOs inside the transaction.
6. **DTO mapping** is plain Kotlin extension functions (`fun QuizEntity.toDto()`), not a mapping library.
7. **Database:** `src/main/resources/db/migration/V<NN>_001__<module>.sql`, starting with `create schema if not exists`.
   Hibernate only validates. `./gradlew :modules:<name>:generateDdl` prints what Hibernate expects as a starting point;
   add indexes for foreign keys and look-ups by course, content and user. NN: user 01, course 02, content 03, media 04,
   quiz 05, flashcard 06, assignment 07, programming 08, skilllevel 09, reward 10, gamification 11, notification 12, ai 13.
8. **Configurable behaviour** is a `Setting` registered through a `SettingsContribution` bean, so administrators can
   change it at run time and a deployment can pin it. Things only an operator may decide (addresses, secrets) are
   `@ConfigurationProperties` under `meitrex.<module>`. For limits, see [A limit](adding-a-feature.md#a-limit).
9. **Errors** the user should read implement `UserFacingException`. Everything else reaches the client as a reference only.
10. **No secrets or personal data in logs.**
11. **GraphQL execution:** resolvers of one request run one after another, data loaders are emptied before each mutation,
    and an answer with more than `meitrex.graphql.max-result-nodes` values is refused with `RESPONSE_TOO_LARGE`. A
    WebSocket is closed with code 4403 when its token expires or its user loses rights; clients reconnect by themselves.
    Limits per user are in `WebProperties` and described in [GraphQL](graphql.md#limits).
12. The old services are a source of behaviour, not of structure: no interface with a single implementation, no Lombok
    look-alikes, no `Optional`, no comments that repeat the code. This is a new start: nothing has to read old databases.

## Tests

`@ModuleTest` starts one module on a real Postgres and mocks other modules with `@MockkBean`. `GraphQlApi.asUser(user)` runs
documents, `PublishedEvents` records events, tables are emptied after each test. Pure logic gets plain unit tests.
Test behaviour through the API: results, access rules, published events, handling of repeated events.

```bash
./gradlew :modules:quiz:compileKotlin      # fast check while writing
./gradlew :modules:quiz:test
./gradlew build                            # everything
```

`-PbuildRoot=<dir> --project-cache-dir <dir>` gives a build its own outputs, so that several can run on one checkout.
