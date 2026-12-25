# How things travel

Four paths explain most of the platform: a request, an event, a file and a build. When something goes wrong, find the step
where it stops.

## A request

```mermaid
sequenceDiagram
  participant B as Browser
  participant S as Core: security
  participant U as Modules user and course
  participant M as Module
  participant P as PostgreSQL
  B->>S: POST /graphql with an access token
  S->>S: check signature, issuer and expiry
  S->>U: nickname and memberships
  U-->>S: LoggedInUser
  S->>M: query or mutation
  M->>M: may this user do it?
  M->>P: read or write, one transaction
  M-->>B: data, errors
```

- The browser gets its token from Keycloak and sends it with each request. The core has no session and no cookies.
- `CurrentUserFactory` builds the `LoggedInUser` for every request anew. A changed membership therefore counts at once. The
  roles of the whole platform are in the token, so a change to them counts with the next token.
- Every module checks access itself. See [Permissions](permissions.md).
- The fields of one request are resolved one after another. Fields of other modules are loaded in batches. See
  [GraphQL](graphql.md).

Subscriptions use a WebSocket at `/graphql-ws`. The token comes with the first message. The core closes the connection when
the token expires, at the latest after 15 minutes, and when the user loses a role in a course. The web application then
connects again by itself. A subscription checks access when it starts, so it has the new rights after that.

## An event

This is what happens after a student has finished a quiz.

```mermaid
sequenceDiagram
  participant Q as quiz
  participant D as stored events
  participant C as content
  participant O as other modules
  participant N as notification
  Q->>D: ContentProgressedEvent
  Q-->>Q: answer to the student
  D->>C: after the commit
  C->>C: store the attempt
  C->>D: UserProgressUpdatedEvent
  D->>O: each on its own
  O->>O: levels, scores, points, quests
  O->>D: NotificationEvent
  D->>N: store, send to the browser
```

The event is stored in the same transaction as the answers. `content` works out what is learned and what is open now. The
other modules are `skilllevel`, `reward` and `gamification`. The student gets the result of the quiz before levels and points are updated. If one of the listeners fails, the others are
not affected, and the platform calls it again. See [Events](events.md).

## A file

Files never pass through the core. Browser and docproc exchange them with the object storage directly, using addresses that
the core signs and that expire.

```mermaid
sequenceDiagram
  participant B as Browser
  participant C as Core: media
  participant S as Object storage
  participant A as Core: ai
  participant D as docproc
  B->>C: createMediaRecord
  B->>C: createMediaRecordUpload with the size
  C-->>B: address for this size, valid 15 minutes
  B->>S: PUT the file
  B->>C: confirmMediaRecordUpload
  C->>S: check, copy to final key
  C->>A: MediaRecordFileCreatedEvent
  A->>D: process, with signed addresses
  D->>S: read the file, write previews
  D-->>A: text, pages, scenes
  A->>A: store, ask models
```

- An uploaded file is not trusted. It counts only after the check, and the copy makes sure that nobody can replace it
  afterwards through the same address.
- If the browser never confirms, a job finds the file within seconds.
- The work of the module `ai` is a queue in the database. It survives a restart, and it is repeated if docproc or a model
  fails.
- Addresses for downloads are valid for 6 hours, long enough for a lecture with pauses.
- Without docproc and AI models files can still be uploaded, watched and downloaded. Only search, previews and the tutor
  miss them.

The details are in [AI and documents](../design/ai-and-documents.md#_6-ingestion).

## A build

```mermaid
sequenceDiagram
  participant G as git client
  participant C as Core: programming
  participant A as build-agent
  participant K as Container
  G->>C: git push over HTTPS
  C->>C: check token, branch and size
  C-->>G: accepted, build queued
  A->>C: ask for work
  C-->>A: job with a lease, then the files
  A->>K: run the tests without network
  K-->>A: result files
  A->>C: result and log
  C->>C: grade, tell content and assignment
  C-->>G: live status on the page of the exercise
```

- The agent asks the core for work, never the other way round. It needs no open port and no access to the repositories.
- A job has a lease of 60 seconds, which the agent renews. If the agent dies, the job goes back to the queue.
- What the container reports is the word of a student's program. The core checks it against the list of tests that the
  sample solution has produced.

The rules for grading and the limits of the isolation are in
[Programming exercises](../design/programming-exercises.md#_5-build-and-grading-flow).
