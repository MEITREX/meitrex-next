# Demo data

Fills a running MEITREX through its public GraphQL API with three courses, so that every page has something to show:

| Course | Shows |
|--------|-------|
| Software Engineering Fundamentals | A course in progress: learned, open and locked stages, a chapter that has not started, slides and a video, all types of questions, flashcards, an exercise sheet with partly entered grades, submissions, a UML exercise with attempts, a programming exercise with failing and passing submissions, forum threads |
| DevOps and Software Quality | A smaller second course |
| Scientific Writing for Engineers | A course in which most features are switched off |

They belong to the user `lecturer` of the demo realm (`deploy/compose/realm`); `tutor`, `student1` and `student2` take part.
`student1` has also taken the survey on player types, and bought and equipped an item. The content is in `courses.mjs`.

`./demo` starts the finished containers and loads them, and `./dev` does so for development. `./demo` runs the script in a
container (`container.mjs`). To run it directly on a system that is already up:

    node tools/demo-data/seed.mjs

This needs Node 22 or newer, and nothing else but Git for the programming exercise. That exercise is made only if programming
exercises are switched on, and gets submissions only if a build agent runs, see "Optional parts" in
[`docs/operations/compose.md`](../../docs/operations/compose.md). The first build may take minutes, because the image is downloaded.

The script can be started again at any time, also after it was interrupted: what exists under its name stays as it is, what is
missing is added. To start afresh, delete the courses as `lecturer`.

No flashcard is due on the first day, because the shortest pause is one day. To see some at once:

    docker compose -f deploy/compose/compose.yaml exec postgres psql -U meitrex -c \
      "update flashcard.flashcard_progress set next_learn = now() where not last_successful"

| Variable                 | Default                                 |
|--------------------------|-----------------------------------------|
| `MEITREX_GRAPHQL_URL`    | `http://localhost:8080/graphql`         |
| `MEITREX_OIDC_AUTHORITY` | `http://localhost:9009/realms/meitrex`  |
| `MEITREX_DEMO_PASSWORD`  | `meitrex-demo`                          |

The script signs in with user name and password, which the client `frontend` allows only in the demo realm
(`MEITREX_DIRECT_GRANTS`).
