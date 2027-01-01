# Running it on one machine

Docker Compose starts the finished platform on your computer, for trying it out and for demonstrations. To change its code, use
`./dev`, see [Set up](../development/setup.md).
**Not for real use:** passwords are public and there is no TLS. All ports are bound to localhost. For real use, see
[kubernetes.md](kubernetes.md).

You need Docker with a recent Compose (2.24 or newer) and about 6 GiB of free memory.

## Start

```bash
./demo
```

builds and starts everything and loads three example courses. Without the courses:
`docker compose -f deploy/compose/compose.yaml up -d --build`.

Then open <http://localhost:3005>. The first build takes several minutes.

| User | Role |
|---|---|
| `admin` | Administrator of the platform |
| `lecturer` | Lecturer; owns the example courses |
| `tutor` | Tutor in the first and third example course |
| `student1`, `student2` | Students |

The password is `meitrex-demo` for all of them. The Keycloak console is at <http://localhost:9009>, user
`admin`, password `admin`; the console of the file storage at <http://localhost:9001>, `meitrex` / `meitrex-storage`.

`./demo stop` stops everything, `./demo reset` also deletes all data. `./demo seed` adds what is missing of the example courses.

## Optional parts

Copy `deploy/compose/.env.example` to `deploy/compose/.env`. Each part needs its profile and its switch:

| Profile | Switch | Adds |
|---|---|---|
| `ai` | `MEITREX_DOCPROC_ENABLED=true` | Previews and texts of uploaded files |
| | `MEITREX_AI_ENABLED=true` | Tutor and semantic search; needs an API or the next profile |
| `litellm` | | A LiteLLM gateway to a model server, by default Ollama on your computer |
| `programming` | `MEITREX_PROGRAMMING_ENABLED=true` | Programming exercises with automatic grading |

**The build agent of the profile `programming` controls your computer.** It starts containers through the Docker socket, and
whoever can use that socket is as good as root. For your own machine that is acceptable; for anything others use, run the
agent on a separate machine or VM that has no other duty, or take Kubernetes.

The images for the builds are published with each release. To build them yourself: `backend/build-agent/images/build.sh`.

Other things in `.env`: ports, `TIME_ZONE` (when a day begins and ends for quests and streaks, default `Europe/Berlin`), and
`CORE_CONFIG_JSON` for any other property of the core. To use released images instead of building them, set
`MEITREX_REGISTRY` and `MEITREX_VERSION` and leave out `--build`.

## When something doesn't work

- **A port is taken:** set another one in `.env`. Containers and addresses follow.
- **Changes to the realm don't appear:** it is imported once. Change it in the console, or start afresh with `./demo reset`.
- **Uploads have no preview and docproc logs `landlock_missing`:** the kernel lacks a protection against malicious files.
  Update Docker or the system; for a trial, set `DOCPROC_REQUIRE_LANDLOCK=false` in `.env`.
- **Several copies side by side:** `docker compose -p <name>` with other ports.
