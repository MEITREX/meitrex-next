# Set up

```bash
./dev
```

This one command starts MEITREX from the source code, with example courses and users, on Linux, macOS and in WSL on Windows.
When it is ready it prints the addresses and users. Open <http://localhost:3005> and sign in as `lecturer` or `student1`; the
password is `meitrex-demo` for all users.

## What you need

- Docker with Compose 2.24.4 or newer
- Node.js 22.22 or newer with Corepack (from Node.js 25 on: `npm install --global corepack`)
- a JDK, version 17 or newer. It only starts Gradle, which downloads the JDK 25 that MEITREX runs with.
- 8 GiB of free memory

`./dev` checks this and says what is missing. The first start downloads roughly 2 GB and takes some minutes, later ones about
ten seconds.

On Windows, keep the repository inside of the Linux file system of WSL; otherwise changes are noticed late or not at all.

**Without installing anything:** open the repository in VS Code with the extension Dev Containers, or in GitHub Codespaces, and
run `./dev` there. Codespaces works from the VS Code application only, not in the browser, because sign-in and files use
addresses on `localhost`. This way has not been tried in Codespaces yet.

## What runs

| Part | From | Address |
|---|---|---|
| Web application | `frontend`, Vite | <http://localhost:3005> |
| Core | `backend`, Gradle | <http://localhost:8080> |
| Database | container | `localhost:5432`, database, user and password `meitrex` |
| File storage | container | `localhost:9000`, console on <http://localhost:9001>, `meitrex` / `meitrex-storage` |
| Sign-in (Keycloak) | container | <http://localhost:9009>, `admin` / `admin` |

Further parts start on request, because they need more time and memory:

| Command | Adds |
|---|---|
| `./dev --with docproc` | Previews, texts and search of uploaded files |
| `./dev --with programming` | Programming exercises and a build agent. Builds images the first time |
| `./dev --with ai` | Tutor, hints, search by meaning. Add `docproc`, or there are no texts to answer from |
| `./dev --all` | All of them |

**Without a language model**, a stand-in answers: it searches the course material and quotes it, without understanding anything.
That is enough to work on the tutor offline. For a real model, copy `deploy/compose/.env.example` to `deploy/compose/.env` and
set `MEITREX_AI_BASE_URL`, `MEITREX_AI_API_KEY` and the names of the models.

Ctrl+C ends the core and the web application. The containers keep running, so that the next start is fast; `./dev stop` ends
them too. Data stays in both cases.

## Daily work

| You change | Then |
|---|---|
| A page, component or style in `frontend` | Nothing, the browser follows |
| A GraphQL document in `frontend` | Nothing, Relay's code is generated again |
| Kotlin or `application.yaml` | Press `r` and Enter in the window of `./dev`. If it doesn't compile, the old version keeps running |
| The GraphQL schema in `backend/schema` | `r` and Enter, then `pnpm merge-schema` in `frontend` |
| A database migration | `./dev reset`, then `./dev`. There is no released version yet, so migrations are edited in place |
| `services/docproc` | Ctrl+C and `./dev --with docproc` |
| The realm or the demo users in `deploy` | `./dev reset`, then `./dev` |
| Packages in `package.json` or `libs.versions.toml` | Ctrl+C and `./dev`; for the backend `r` is enough |

The window shows warnings and errors only. The complete output is in `.dev/logs`, one file for each part. For the containers:
`docker compose -p meitrex-dev logs`.

To try the API, get an access token, which is valid for some minutes: `./dev token student1`. See [GraphQL](graphql.md).

## Debug the core

**Attach a debugger:** start with `./dev --debug` and connect it to `localhost:5005` (IntelliJ: *Remote JVM Debug*).

**Or start the core in the IDE:** `./dev --no-core` starts everything else and waits. Run the class `MeitrexApplicationKt` of
the Gradle project `app` with JDK 25 and the environment file `.dev/core.env`, which `./dev` writes.

## Run tests

Tests need Docker, but not `./dev`; they start a database of their own.

```bash
cd backend && ./gradlew :modules:quiz:test
cd frontend && pnpm lint
cd services/docproc && uv run pytest -n 4
```

## Demo data

`./dev` fills a new database with the courses that `tools/demo-data/README.md` describes. It does so once, so your changes stay.

- `./dev seed` adds what is missing, for example a course you have deleted.
- `./dev reset` deletes everything, and the next start begins afresh. It asks first; `--yes` skips the question.

## When something doesn't work

- **A port is taken:** the message names the program. Stop it, or set another port in `deploy/compose/.env`, for example
  `CORE_PORT=18080`. After changing `FRONTEND_PORT`, also run `./dev reset`, because the sign-in knows the address.
- **The core doesn't start:** the reason is on the screen, and complete in `.dev/logs/core.log`.
- **Two checkouts side by side:** give the second one other ports and `COMPOSE_PROJECT_NAME=meitrex-dev-2` in its
  `deploy/compose/.env`.
- **Java processes are left after Ctrl+C:** those are Gradle and the Kotlin compiler, waiting for the next build. They end by
  themselves after some hours of rest, or with `./gradlew --stop` in `backend`.
- **The computer runs out of memory:** leave out parts, or close the IDE's own Gradle.
