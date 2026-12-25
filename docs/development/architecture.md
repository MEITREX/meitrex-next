# Architecture

MEITREX is one server application, the **core**, with a web application in front of it and two helpers beside it. This page
shows the parts and says why they are separate. How they work together in one task is in [How things travel](flows.md).

## Surroundings

```mermaid
flowchart LR
  U[Students, tutors,<br/>lecturers] --> M
  O[Administrators] --> M
  G[git client<br/>or IDE] -->|programming exercises| M
  M[MEITREX]
  M -->|accounts, sign-in| K[Keycloak]
  M -->|optional| L[AI models behind an<br/>OpenAI-compatible API]
  M -.->|link, optional| E[EduIDE]
```

Accounts live in Keycloak only. MEITREX stores the id of a user and asks Keycloak for the name. AI models and EduIDE are
optional: without them their features are off and everything else works.

## Processes

```mermaid
flowchart LR
  B[Browser] --> F[frontend<br/>nginx, React]
  B -->|GraphQL| C
  B -->|files| S[(RustFS<br/>object storage)]
  G[git client] -->|HTTPS| C[core<br/>Kotlin, Spring Boot]
  C --> P[(PostgreSQL<br/>pgvector)]
  C --> S
  C --> K[Keycloak]
  C --> D[docproc<br/>Python]
  C --> R[(git repositories<br/>volume)]
  D --> S
  A[build-agent<br/>Kotlin] -->|asks for work| C
```

| Process | Task | Why it is separate |
|---|---|---|
| core | Everything with rules or data: courses, exercises, gamification, tutor, git server | |
| frontend | Serves the web application as static files | Can be cached and scaled without the core |
| docproc | Text, previews and scenes of uploaded files | Needs LibreOffice and ffmpeg, opens files nobody has checked. See [Document processing](docproc.md) |
| build-agent | Runs the code of students in containers | Student code must not run near the database |

All state is in PostgreSQL, in the object storage and on the volume with the git repositories. docproc and the build agent
keep nothing.

There is no message broker, no gateway and no service mesh. Modules call each other inside the process, and
[events](events.md) are rows in the database.

## Inside the core

The core consists of modules with strict borders. Each has its own Gradle project, its own part of the GraphQL schema and
its own database schema.

```mermaid
flowchart TB
  app[app<br/>starts everything]
  subgraph modules[modules]
    direction LR
    course ~~~ content ~~~ quiz ~~~ more[10 more]
  end
  app --> modules
  modules --> platform[platform<br/>security, settings, storage, events, errors]
  modules --> contracts[contracts<br/>interfaces, events]
  modules --> schema[schema<br/>GraphQL, DTOs]
  platform --> contracts --> schema
```

A module never depends on another module. It can do two things instead:

- **Call** an interface from `contracts`, such as `CourseApi`, when it needs an answer now.
- **Publish an event**, when others may react and nobody waits for them.

`ModuleBoundariesTest` fails if a module breaks this. What each module does is in [Modules](modules/index.md).

This gives most of what separate services promise, clear borders and separate data, without their price: a call can't get
lost on the network, a change to several modules can share a transaction, and a developer starts one process.

## Several replicas

The core runs with one replica if programming exercises are on, because the git repositories are on a volume that one pod
mounts. Without them it can run with several. Code must therefore not rely on being the only instance:

- Jobs that run on a schedule claim their work in the database first (`for update skip locked`, or an update that finds each
  row once).
- Notifications reach the replica to which the user is connected through `LISTEN` and `NOTIFY` of PostgreSQL.
- Caches in memory hold only what may be a few seconds or minutes old, such as [settings](modules/platform.md#settings).

## Where the code is

| Directory | Content |
|---|---|
| `backend/schema` | GraphQL schema, one folder per module |
| `backend/contracts` | Interfaces and events between modules |
| `backend/platform` | [What all modules use](modules/platform.md) |
| `backend/modules/<name>` | One module |
| `backend/app` | Main class, tests of the whole application |
| `backend/build-agent` | Build agent and the images for exercises |
| `services/docproc` | Document processing |
| `frontend` | [Web application](frontend.md), theme of the sign-in pages |
| `deploy` | Helm chart, Docker Compose |
| `tools` | Development environment, example courses |
| `docs` | This documentation |
