# Testing

Tests describe what the platform does, seen from outside: results, access rules, events, repeated events. They don't repeat
the structure of the code, so you can rearrange it without touching them.

| Kind | Where | What it covers | Runs with |
|---|---|---|---|
| Unit test | In the module | Pure logic: scores, intervals, corrections | Nothing |
| Module test | In the module | One module through its GraphQL operations and events | PostgreSQL |
| Scenario | `backend/app/src/test` | The whole application over HTTP | PostgreSQL, RustFS |
| docproc | `services/docproc/tests` | Real files through the HTTP contract | The image, for LibreOffice and ffmpeg |
| Frontend | `frontend` | Types, lint rules, every query against the schema, contrast of colours | Node.js |

Containers start by themselves. You only need Docker.

## Module tests

```kotlin
@ModuleTest
class FlashcardTest(@Autowired val api: GraphQlApi, @Autowired val published: PublishedEvents) {
    @MockkBean lateinit var content: ContentApi

    @Test
    fun `learning needs access and an existing card`() { … }
}
```

- `@ModuleTest` starts one module. All `XxxApi` of other modules that it uses need a `@MockkBean`.
- `api.asUser(user).document("…")` runs a GraphQL document. `userInCourse(courseId, role)` and `superUser()` make users.
- `published.of<ContentProgressedEvent>()` returns the events of this test.
- All tables are emptied after each test.

Name a test after the rule it proves, as a sentence.

```bash
./gradlew :modules:flashcard:test
./gradlew :modules:flashcard:test --tests '*locked set*'
```

## Scenarios

A scenario starts the application as it is deployed and uses it through HTTP. Only Keycloak is replaced, by a key that signs
the tokens. The scenarios share one application, so each works with its own course and its own users.

| Scenario | Question |
|---|---|
| `TeachingScenario`, `LearningScenario`, `GamificationScenario`, `ProgrammingScenario` | Do the modules work together? |
| `AccessScenario` | Can the wrong person use an operation? See [Permissions](permissions.md#tests) |
| `CoursePageScenario` | Does the number of SQL statements stay the same when a course grows? |
| `CrashScenario` | Is everything counted exactly once if the process dies? |
| `AllFeaturesScenario` | Does the application start with all features on while no model answers? |

Add one if your feature needs several modules. `app.settle()` waits until all listeners are done.

```bash
./gradlew :app:test --tests '*AccessScenario'
```

Three more tests in `:app` guard the structure: `ModuleBoundariesTest` (no module uses another), `SchemaCoverageTest` (each
field of the schema is implemented) and `SettingsReferenceTest` (the [list of settings](../reference/settings.md) is up to date).

## AI models

Tests never call a model. `FakeOpenAiServer` in the tests of the module `ai` answers like one. You can also run it as
a server and point the application to it:

```bash
./gradlew :modules:ai:fakeOpenAi -Pport=4000
```

`./dev --with ai` does this for you, see [Set up](setup.md).

## docproc

The commands are in the [README](../../services/docproc/README.md) of the service. Outside of the image, tests that need
LibreOffice or ffmpeg are skipped, so run the image before you finish. Some tests check the
[confinement](docproc.md#confinement): no network, no environment, limits for memory and size.

## Frontend

```bash
cd frontend
pnpm lint
pnpm check-format
pnpm test
```

There are no automatic tests of the pages yet. Look at a changed page yourself: as a student and as a lecturer, at 375 and
1366 pixels, light and dark, once with the keyboard only. The [UI guide](ui-guide.md#rules) has the rules to check.

## Before a release

The checks of GitHub Actions don't start the chart in a cluster and don't click through the application. Install the chart in a test
namespace and go through the [checklist for lecturers](../guide/lecturer/checklist.md) once.
