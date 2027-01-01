# MEITREX

MEITREX is a learning platform for university courses. Lecturers put chapters, slides, videos and exercises online; students
work through them at their own pace, see their skills grow and can ask a tutor that knows the course material.

## Try it

With [Docker](https://docs.docker.com/get-started/get-docker/) running, one command builds and starts everything and fills it
with three example courses, users and student work:

```bash
./demo
```

The first time takes several minutes. Then open <http://localhost:3005> and sign in; the password is always `meitrex-demo`:

| User | To see |
|---|---|
| `lecturer` | How courses are made, graded and evaluated |
| `student1` | A course in progress, with points and learned skills |
| `student2` | The same as a student who has only begun |
| `tutor`, `admin` | Grading for a lecturer; administration of the platform |

Change whatever you like: `./demo reset` deletes everything, and `./demo` starts afresh. `./demo stop` only stops it.
On Windows, run it in WSL. AI tutor, programming exercises, other ports: [docs/operations/compose.md](docs/operations/compose.md)

## What it can do

- **Courses** with chapters, learning paths, prerequisites and suggestions for what to do next
- **Material**: slides, documents and videos, with search down to the page or minute
- **Exercises**: quizzes, flashcards with spaced repetition, assignments, UML diagrams
- **Programming exercises**: integrated git server, automatic grading in isolated containers, optional IDE in the browser
  with [EduIDE](docs/operations/eduide.md)
- **AI tutor**, optional: answers with references to the material, gives hints and feedback. Works with any
  OpenAI-compatible API
- **Gamification**: points, streaks, quests, leaderboards, each of which can be switched off

Documentation for students, lecturers, administrators and developers: <https://meitrex.github.io/meitrex-next/>

## Install it

Two values are required, the address and who may connect to the pods, here for ingress-nginx:

```yaml
# values.yaml
hosts:
  app: learn.example.org
networkPolicy:
  ingressFrom:
    - namespaceSelector: {matchLabels: {kubernetes.io/metadata.name: ingress-nginx}}
```

```bash
helm upgrade --install meitrex oci://ghcr.io/meitrex/meitrex-next/charts/meitrex --version <version> \
  --namespace meitrex --create-namespace --values values.yaml
```

Requirements, switches, secrets, backup and upgrades: [docs/operations/kubernetes.md](docs/operations/kubernetes.md)

## How it is built

```mermaid
flowchart LR
  B[Browser] --> F[frontend<br/>React] & C & S
  G[git client, EduIDE] --> C
  C[core<br/>Kotlin, Spring Boot] --> P[(PostgreSQL<br/>pgvector)]
  C --> S[(RustFS<br/>files)]
  C --> K[Keycloak<br/>sign-in]
  C --> D[docproc<br/>Python]
  C --> L[OpenAI-compatible API]
  A[build-agent<br/>Kotlin] --> C
  D --> S
```

The core is one application made of modules. They call each other through interfaces and events inside the process, so there
is no message broker and no gateway. Separate processes exist only where they must: document processing needs LibreOffice and
ffmpeg, and student code must not run near the core.

| Directory | Content |
|---|---|
| [`backend`](docs/development/backend.md) | Core with its modules, and the build agent |
| [`frontend`](frontend/README.md) | Web application, sign-in pages |
| [`services/docproc`](services/docproc/README.md) | Document and video processing |
| `deploy` | Helm chart, Docker Compose, guide for EduIDE |
| [`tools/demo-data`](tools/demo-data/README.md) | Example courses |
| `docs` | Operations, development, design |

## Work on it

```bash
./dev
```

starts everything from the source code with example courses, says what is missing on your computer, and prints the addresses
and users. It needs Docker, Node.js and a JDK. How to work with it, debug and test: [Set up](docs/development/setup.md);
everything else for developers: [docs/development](docs/development/index.md).

GitHub Actions runs the checks of the parts a change touches. A tag `v1.2.3` on `main` publishes the images and the
chart with the version 1.2.3. Found a security problem? See [SECURITY.md](SECURITY.md).

## Licence

[MIT](LICENSE). MEITREX builds on the work of many others: [ACKNOWLEDGEMENTS.md](ACKNOWLEDGEMENTS.md)
