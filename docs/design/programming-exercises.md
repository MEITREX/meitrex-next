# Programming exercises

Integrated git server, auto-grading and optional launch in EduIDE. Implemented in `backend/modules/programming` (core) and `backend/build-agent` (own process and image).

Reference clones this was read against: Artemis `d6c6b86e`, EduIDE-control-plane `961d40b`, EduIDE-Helm `b39b0a0` (chart 3.2.0), scorpio `f9e4a8c`, EduIDE Docs `0471f3f`. Paths marked CP, Helm, Scorpio, Docs and Artemis are relative to those repositories; `A:` stands for `src/main/java/de/tum/cit/aet/artemis/` in Artemis.

Checked with real clients and containers: git clone and push, offline Gradle, Maven and pytest builds, hostile submissions in Docker. Checked against a simulated API only: the Kubernetes executor. Not checked: the launch in a real EduIDE.

## 1. Decisions

| Topic | Decision | Why |
|---|---|---|
| Relation to assignments | A programming exercise is an `Assignment` of type `CODE_ASSIGNMENT`; there is no other kind of code assignment | Content, stages, gradings, progress and the lecturer grading list work as for every assignment |
| Repository lookup | URL slug is looked up in the table `repository`; on disk a repository is `<base>/<aa>/<uuid>.git` | A URL never becomes a file path, so there is no path traversal to guard against |
| Build input | The core sends the agent one zip with the files of the exact commits. The agent has no git and no repository credential | Artemis needs per-job clone tokens and an address registry for this (`A:localci/service/BuildJobCloneTokenService.java`); we drop both |
| Tokens | `mxg_<id>_<HMAC-SHA256(server key, id)>`; the database stores the id, scope and expiry, not the token | A database leak yields no credential, and the same token can be derived again, which the EduIDE launch needs (section 9.4) |
| Test sandbox | Container isolation only; Ares (TUM, in-JVM sandbox) may be added by a course in its tests repository | See the limits in section 8.4 |
| EduIDE | Landing page deep link, **standalone** edition, repository URL with token in the URL fragment. No Artemis URL or token is sent | Section 9 |
| Core replicas | One replica, volume `ReadWriteOnce` | JGit on a shared network volume is untested by us. More replicas also need a broadcast for the subscription |

Not in the first version: SSH, browser code editor, teams, exams, static code analysis, manual tutor corrections, plagiarism checks, late submissions with a deduction, branches other than the default branch.

## 2. Domain model

Postgres schema `programming`, see `V08_001__programming.sql`. Ids of other modules are plain UUIDs without foreign keys. What the columns do not say:

- `exercise.assessment_id` is the content id and the assignment id. `exercise_key` (random) and `short_name` are part of URLs and never change.
- `total_credits` is a copy, because every grading needs it. A change goes to both in one transaction (`AssignmentApi.changeCodeCredits`); `requiredPercentage` can change and is read from the assignment module.
- `exercise.ready` becomes true when the solution build has passed all tests that count. Until then students cannot start (`NOT_READY`).
- `exercise.announced`: a minute job has sent "New programming exercise" to the members of the course. It does so once, as soon as the exercise is ready and released, not yet over and not switched off in the course. Results are not announced, they appear live on the page.
- `submission` is one accepted push to `main`, or a staff build. `pushed_at` is the server's time, never the commit date. `job_id` and `result_id` point to the newest ones; older jobs and results stay.
- `build_job.config` is a snapshot of image, phases and limits.
- `git_token` holds no token, only what is needed to derive and check it.
- `participation.reported_credits` and `progress_correctness` say what other modules were told last, so that nothing is reported twice.

Student repositories start as **one new root commit** with the tree of the template's `main`. The template history is not copied, because it may contain parts of a solution.

### Deleting

- **Content or course:** the exercise with all rows and repositories.
- **Data of a user** (`UserDataDeletionEvent`, for one course or everything): participations with extension, repository, submissions, builds, results and logs; all git tokens. Waiting builds disappear, and a running one is stopped with its next heartbeat (15 s). `submission.pushed_by` of staff builds, and of builds that staff have started for students, becomes `DELETED_USER`.
- What arrives later changes nothing: the token is gone, a push that was already running finds no row, and the lease of a build is lost (`409`).
- **Files** take no part in transactions. So the transaction that deletes a repository also writes its id to `repository_removal`, and a job deletes the files within a minute and tries again until they are gone, also after a restart. It waits for a push that is running, and does nothing while the volume is missing. New repositories are listed there first as well, with a delay of an hour, so that a crash while one is created leaves nothing behind. With `ENABLED=false` the job does not run: the files stay until the module is on again, or the operator deletes the volume.
- **What stays:** commits in template, solution and tests carry the name and address that their author has set in git. Removing them means rewriting the history of that repository, which breaks every clone and the commits that builds refer to. Backups are the operator's: after restoring one, the deletions since then have to be repeated.
- Paths, URLs, container names, Kubernetes labels and log lines contain random ids of repositories and builds, never a name or the id of a user. The text of an exception can contain ids.

## 3. GraphQL

`backend/schema/src/main/resources/graphql/programming/programming.graphqls`. Staff means TUTOR or ADMINISTRATOR of the course.

The student view never carries: names or counts of `NEVER` tests, names of unreleased tests, full credits before the release, the staff log, `setup`, the problem statement before the release date.

Staff see everybody through `setup.participations`: repository, `submissions(first: 1)` for the latest build state, and `counted.result.credits`.

`programmingParticipation` gives one of them with all submissions; its owner may ask too.

The subscriptions `programmingBuildStatus` (one participation) and `programmingExerciseBuildStatus` (staff: all of an exercise, with template and solution) have an in-process publisher; access is checked when they start. `BuildStatus.repositoryId` says whose build it is. The page also queries `programmingSubmission` on connect and every 15 s while a build is open, so a lost event only costs time.

## 4. Git server

JGit 8 `GitServlet` on `/git/*` (servlet stack, which the core uses), HTTP(S) smart protocol only: `setAsIsFileService(DISABLED)`. Structure after `A:localvc/service/ArtemisGitServletService.java` and `JGitServletConfiguration.java`.

### 4.1 URLs

```
https://<core host>/git/<exerciseKey>/<slug>.git
slug = <shortName>-template | <shortName>-solution | <shortName>-tests | <shortName>-<8 random chars>   (student)
```

The slug gives a useful directory name after `git clone`. It contains no user name. The resolver takes exactly two path segments, the second ending in `.git`, and looks both up in the database; everything else is 404.

### 4.2 Authentication

- HTTP Basic. The user name is ignored (we hand out `git`); the password is the token. The account password never works, and the error text says so.
- Own `SecurityFilterChain` for `/git/**`: stateless, no CSRF, no JWT, no session. First request without a header gets `401` and `WWW-Authenticate: Basic realm="MEITREX git"`.
- Verification: recompute the HMAC and compare in constant time, only then load the row, check `revoked_at` and `expires_at`, and read the user's role in the course **now**. So a token does not outlive the membership, and guessing never reaches the database. The id alone has 130 random bits, so failed attempts are not counted.
- Lifetimes: `CLONE` 180 days, `STAFF` 90 days, `IDE` 30 days. A valid token with at least 48 h left is handed out again instead of a new one.
- Never log the `Authorization` header, the launch URL or a clone URL with user info.

### 4.3 Authorization

| Repository | Student (member of the course) | TUTOR | ADMINISTRATOR |
|---|---|---|---|
| template | none | read | read, push |
| solution | none | read | read, push |
| tests | **none, ever** | read | read, push |
| student, own | read from the start; push while the window is open | as student for the own one | as student for the own one |
| student, other | none (404) | read | read |

- "None" answers 404, so a repository's existence does not leak.
- A realm super user is treated as ADMINISTRATOR.
- **Push window**: released, before the later of due date and personal extension (an extension never shortens), submission limit not reached (policy `LOCK`), content available to the student or already learned. The check runs in the filter and again in the pre-receive hook, because a push can take long.
- Reading the own repository stays allowed after the due date.
- `local_clone = false` refuses `CLONE` tokens. It does not stop a determined student, because the token from the IDE works elsewhere; the UI says "not offered", not "prevented".

### 4.4 Rules for a push

Checked in `PreReceiveHook`, following `A:localvc/service/LocalVCPrePushHook.java`:

- exactly one command per push, only `refs/heads/main`, no deletion, no force push (for anybody);
- only regular files: no symlinks, no submodules, no path part that denotes a `.git` directory (also NTFS and HFS spellings);
- pack at most 100 MiB, object 20 MiB, file 10 MiB, tree at most 20 000 entries, depth 100, total 200 MiB (tests and solution 500 MiB), 120 s timeout;
- the tests repository must not contain a top-level `assignment` entry.

One push at a time per repository and per student (`409` otherwise), or two parallel pushes could both be the last one that the policy allows, or both use the last space.

**Space.** All repositories of a student together may take `STUDENT_QUOTA_MB`, a staff repository 1 GiB. The filter refuses a push without room before JGit reads anything, and the pack may not be larger than the room that is left. JGit stores a pack before the hook runs, so if the push does not move `main`, the core deletes the new pack files at once. Artemis uses a quarantine for this (`PushQuarantine.java`, `QuarantinedReceivePack.java`). A nightly garbage collection packs the rest; it skips a repository that receives a push.

### 4.5 After a push

The post-receive hook updates `head_sha` and, in one transaction:

| Repository | Effect |
|---|---|
| student | insert `submission` and `build_job` (priority 10); older `QUEUED` jobs of the participation become `SUPERSEDED` |
| template, solution | insert `submission` and `build_job` (priority 20) |
| tests | jobs for solution and template with the new `tests_sha`; the UI offers "rebuild all" and does not start it |

If that transaction fails, the push stays accepted and the student sees that it is saved but not queued. The core tries again every minute as long as it runs; after a restart `requestProgrammingBuild` repairs it.

After commit the module publishes `StudentCodeSubmittedEvent` (section 10).

## 5. Build and grading flow

### 5.1 Sequence

```mermaid
sequenceDiagram
  autonumber
  participant S as git client or IDE
  participant G as core: git servlet
  participant D as Postgres
  participant A as build agent
  participant C as build container
  participant R as core: grading
  S->>G: git push (Basic token)
  G->>G: authenticate, authorize, pre-receive checks
  G->>D: submission + build_job QUEUED
  G-->>S: "Build queued: <link>"
  A->>G: POST /internal/build-agent/v1/claim
  G->>D: FOR UPDATE SKIP LOCKED, RUNNING, lease 60 s
  G-->>A: job, limits, lease token
  A->>G: GET /jobs/{id}/input
  G-->>A: zip (tests at root, assignment/)
  A->>C: create, copy input, run phases without network
  loop every 15 s
    A->>G: POST /jobs/{id}/heartbeat {phase}
    G-->>A: continue or cancel
  end
  A->>C: stop all processes, collect result files, delete
  A->>A: parse JUnit XML with limits
  A->>G: POST /jobs/{id}/result
  G->>R: validate, grade
  R->>D: result, test_result, build_log, job state
  R-->>S: subscription programmingBuildStatus
  R->>R: upsert Grading, publish content-progressed (section 6.3)
```

### 5.2 Job states

`QUEUED → RUNNING → SUCCEEDED | BUILD_FAILED | TIMED_OUT | ERROR`, and from `QUEUED` also `SUPERSEDED` or `CANCELLED`.

- An exercise that cannot be built at present (it needs `EGRESS` and that is off, or its image is not allowed) gets an `ERROR` job at once. `BuildStatus.error` tells staff why; the student only reads that the commit is saved. Limits and switches count as they are when the job is queued, not when the exercise was saved.
- `SUCCEEDED`: tests ran, also when some failed. A build that ends its own container, for example with a fork bomb, is `BUILD_FAILED`. `BUILD_FAILED`: a phase before the tests failed, or no expected result file exists. Both `BUILD_FAILED` and `TIMED_OUT` are the student's result with 0 credits.
- `ERROR`: infrastructure (image pull, agent, container runtime). It never counts as a submission and never gives 0 credits.
- A lease that expired puts the job back to `QUEUED`; after 3 attempts it is `ERROR`. An agent that is shut down hands its jobs back at once. A late answer with an old lease token gets `409` and is dropped.

Agents claim with `for update skip locked`, lowest priority number first, then the oldest.

## 6. Grading rules

### 6.1 Test cases

- The list comes from the **solution build**. New names are added with weight 1 and `ALWAYS`, or `AFTER_DUE_DATE` while the exercise keeps results closed, until staff decide. Names that are gone become `active = false` and keep weight and visibility in case they come back. Names that only appear in a student build are ignored, so a student cannot add tests.
- An active test that a student build did not report is `NOT_RUN` and counts as failed.
- The same name reported twice in one build is `DUPLICATE` and counts as failed. A forged result file next to the real one ends here. (Artemis sets the whole score to 0.)
- Skipped tests are `NOT_RUN`.
- Names are `<class without package>.<test>`.
- Students cannot start before the solution build has passed every active test that counts (`ready`).

### 6.2 Credits

With tests `T` = active tests that are not `NEVER`, `W` = sum of their weights, and `credits` = `assignment.total_credits`:

```
credits_full    = credits * sum(weight of passed tests in T) / W              (W = 0: 0)
credits_visible = credits * sum(weight of passed ALWAYS tests)  / W
penalty         = policy PENALTY: max(0, n - limit) * policy_penalty
final           = max(0, credits_full - penalty)
```

- Both use the same `W`. A student therefore sees for example "6 of 8, 2 more credits after the due date" (`maxCredits` = credits × visible weight / W), and no number drops at the release.
- `n` is the number of submissions up to and including this one, without `SUPERSEDED`, `CANCELLED` and `ERROR` jobs. Queued and running ones count, so parallel pushes do not get around `LOCK`.
- `LATEST` counts the last graded submission inside the window, `BEST` the one with the highest `final`. A push after the window is refused, so every stored submission is in time.
- Weights, visibility and `total_credits` can change later: results are recomputed from `test_result`, without a build, and the gradings with them. Penalties are absolute credits and keep their size.
- `NEVER` tests are run and stored, count for nothing and are visible to staff only.

### 6.3 Release and progress

- An exercise keeps results closed while **any** of its tests is `AFTER_DUE_DATE` and unreleased, also one that is missing at present. Otherwise a tests repository that is broken for a moment would open everything.
- `AFTER_DUE_DATE` results are released for everybody at `max(due_date, every due_date_override)`, not per student: otherwise a student without an extension could pass the details on. A minute job sets `results_released_at` once no job of the exercise is open any more. An exercise with such tests needs a due date.
- The module writes the `Grading` row through `AssignmentApi.upsertCodeGrading` after every counted result: `achieved_credits` = the value the student may see. Students read `getGradingsForAssignment`, so writing `credits_full` before the release would leak it.
- `ContentProgressedEvent` (type `PROGRAMMING`, `correctness` = final / credits, `success` = correctness ≥ `requiredPercentage`, default 0.5, `responses` = one per `item_id` with the weighted share of its tests):
  - exercise **without** `AFTER_DUE_DATE` tests: published when the share of the counted credits changes, so other total credits alone publish nothing;
  - exercise **with** them: published once, at the release.
- After `results_released_at` is set, extensions and a later due date are refused, and no test can be set to `AFTER_DUE_DATE`.
- Reason: the progress log is append-only and one success marks content as learned for good (`UserProgressDataMapper.isLearned`), so a provisional success could not be taken back. Consequence: such an exercise blocks the next stage until the release if it is required content. The editor warns about this.

## 7. Language templates

Resources in the module, `programming/templates/<id>/`: `template.yaml` plus the trees `template/`, `solution/`, `tests/`. A template is data; adding a language needs no code. An admin may point `meitrex.programming.templates-dir` at a directory with more.

| Id | Phases | Notes |
|---|---|---|
| `java-gradle` | `compile`: `gradle --offline compileJava`, `compile-tests`: `compileTestJava`, `test`: `test` | `gradle` of the image, never `./gradlew`. Libraries from the image through `GRADLE_RO_DEP_CACHE` |
| `java-maven` | `compile`: `mvn -o compile`, `compile-tests`: `test-compile`, `test`: `test` | Libraries from the image: `maven.repo.local.tail` in `MAVEN_ARGS` |
| `python-pytest` | `python3 -m compileall`, `python3 -P -m pytest tests --junitxml=results/tests.xml` | `pythonpath` is in the `pytest.ini` of the tests repository, not in `PYTHONPATH`, so a student file named `pytest.py` is not picked up |
| `generic` | one phase, entered by staff | Any image with `sh`, `tar`, `find`, `sort` and `head` that writes JUnit XML |

Compiler errors of the tests quote test code. So students see the output of `compile` (`studentLog`), and of `compile-tests` only the fixed text in `studentMessage`. A failed phase with neither says that its output is for lecturers. What tests print is not written to the result files, because it would make them too large.

File and directory names that start with `dot_` stand for names with a leading dot.

**No network means that dependencies come from the image.** This is the biggest practical difference from Artemis, where builds have network by default. A course with other libraries builds its own image (`backend/build-agent/images/README.md`), or the admin allows `EGRESS`.

Workspace layout, which the build files of the tests repository rely on:

```
/workspace/              content of the tests repository (build.gradle, pom.xml, pytest.ini, tests)
/workspace/assignment/   only the assignment_paths of the student, template or solution commit
/workspace/results/      free for result files
```

So a student's `build.gradle`, `settings.gradle`, `.mvn/`, `conftest.py` or `pytest.ini` never reaches the build. `assignment_paths = {.}` is allowed for `generic` only.

## 8. Build agent

### 8.1 Internal API

Base path `/internal/build-agent/v1` on the core. The ingress does not route `/internal`. Every request carries `Authorization: Bearer <agent secret>` (compared in constant time); calls for a job also carry `X-Lease: <lease token>`.

| Call | Answer |
|---|---|
| `POST /claim` | `200` with a job, or `204` after waiting up to 20 s |
| `GET /jobs/{id}/input` | `application/zip`, built with JGit from the two commits |
| `POST /jobs/{id}/heartbeat` | `{cancel}`; extends the lease by 60 s |
| `POST /jobs/{id}/result` | `204`, or `409` when the lease is lost. Max 20 MiB |
| `POST /jobs/{id}/failure` | `204`; infrastructure failure only |

Both sides use the types of `contracts/programming/BuildProtocol.kt`. The core trusts the agent but checks the limits again. The agent has no database, no git and no other access.

### 8.2 Executors

`BuildExecutor` opens a `Sandbox`, a `Sandbox` runs commands, and everything else (limits, phases, parsing, upload) is shared. `meitrex.agent.executor = docker | kubernetes`.

The agent turns the zip into a tar with `/input/work` (the files) and `/input/run/<n>.sh` (the phases, which come from the core and not from a repository). The first script copies `/input/work` to `/workspace`. After each phase the agent kills what is left running.

**Docker** (`docker-java`, socket or `DOCKER_HOST`)
1. Pull the image if absent, outside the build time limit (300 s).
2. Create a volume; create, but never start, a loader container with that volume; copy the tar into it; remove the loader.
3. Start the build container with the volume **read-only** at `/input`, small tmpfs mounts over every volume that the image declares, no container log (a build could fill the disk of the host with it), main process a waiting loop of timeout + 120 s, and auto-remove, so an abandoned container ends by itself.
4. One `exec` per phase with a deadline for the sum.
5. Kill all leftover processes (`kill -9 -1` from an `exec`; it spares PID 1, which keeps the container alive), then stream `tar` of the result files out through `exec` (a copy through the API does not see tmpfs).
6. Remove container and volume, including anonymous volumes.

An image that does not exist fails the job for good; any other pull problem hands the job back for another attempt.

**Kubernetes** (`fabric8 kubernetes-client`), idea from `A:buildagent/service/runner/KubernetesBuildJobFactory.java` and `KubernetesBuildJobRunner.java`
- One `Job` per build in a namespace of its own (`backoffLimit: 0`, `activeDeadlineSeconds`, `ttlSecondsAfterFinished: 300`).
- Containers `builder` (exercise image) and `helper` (`busybox`). `emptyDir` `input` is writable in `helper` and read-only in `builder`; `emptyDir` `workspace` has a size limit.
- The agent uploads the input through `exec` in `helper` and runs the phases through `exec` in `builder`, so the pod needs no network at all.
- RBAC of the agent, only in the build namespace: `jobs` create/get/list/watch/delete, `pods` create/get/list/watch/delete (create is for the probe), `pods/exec` create/get.
- Pods carry the label `de.unistuttgart.iste.meitrex.network` with `none` or `egress` for NetworkPolicies.

### 8.3 Isolation

| Control | Docker | Kubernetes |
|---|---|---|
| User | `10001:10001` | `runAsNonRoot`, `runAsUser: 10001` |
| Privileges | `cap-drop ALL`, `no-new-privileges`, default seccomp | the same; namespace enforces Pod Security `restricted` |
| Root file system | read-only | `readOnlyRootFilesystem` |
| Writable | tmpfs `/workspace` (`workspace-mb`), `/tmp` (256 MiB), and 16 MiB over each volume of the image | `emptyDir` with `sizeLimit`, `ephemeral-storage` limits for everything else |
| CPU, memory | `NanoCpus`, `Memory` = `MemorySwap` | limits = requests |
| Processes | `PidsLimit` 512 | kubelet `podPidsLimit`; a pod cannot set it |
| Network | `network=none` | deny-all NetworkPolicy, plus the probe below |
| Credentials | none in the environment | `automountServiceAccountToken: false` |
| Stronger isolation | `runtime` (e.g. `runsc`) | `runtimeClassName` |
| Time | agent deadline, the waiting loop as a backstop | agent deadline, `activeDeadlineSeconds` |

- tmpfs counts against the memory limit in Docker, so the agent sets memory + `workspace-mb`. The mounts need `exec` (Docker's default is `noexec`) and the build user as owner: Gradle loads native libraries from its user home.
- With a read-only root, `HOME` and `GRADLE_USER_HOME` point into `/workspace`.
- The agent does not know the declared volumes of an image in Kubernetes. The container runtime decides about them; `ephemeral-storage` bounds only what the kubelet counts.
- `EGRESS` uses a separate Docker network or a second NetworkPolicy that allows DNS and the internet without private ranges. It is refused unless `allow-egress` is on in the core **and** in the agent, and the admin setting is on.
- **Probe**: many clusters accept a NetworkPolicy and do not enforce it. At start the Kubernetes agent runs a pod that tries to connect to the core and to the Kubernetes API. If a connection works, the agent is not ready and claims nothing. (Idea: `A:buildagent/service/BuildContainerIsolationProbe.java`, which only reports.)
- The Docker socket gives the agent control of the host. For more than a demo, run the agent on its own machine or against rootless Docker.
- Images: optional allowlist of prefixes `builds.allowed-images`; empty means any image that course admins enter.

**Result files**, treated as hostile, parsed in the agent:
- only regular files from the tar, matching `resultPaths` (`[A-Za-z0-9_*./-]+`, no `..`); names are never used as paths;
- at most 200 files, 25 MiB in total, 5 000 tests, 5 000 characters per message, XML depth 50; what exceeds the limits is cut and `truncated` is set;
- StAX with `SUPPORT_DTD = false` and `IS_SUPPORTING_EXTERNAL_ENTITIES = false`; a document with a DOCTYPE is refused;
- a cut archive or a document that is not well-formed gives the tests read so far, never an error of the agent.

### 8.4 What isolation does not give

Student code and tests run in the same container, usually in the same process.

- **It can read the tests while they run.** Students never see the test phase's output or log; they see messages of visible tests. A student can still throw an exception with test source in it. So "hidden" means "not shown by us", not "secret". For Java, Ares in the tests repository blocks file access.
- **It can forge results**, by writing result files or manipulating the test framework. `NOT_RUN`, `DUPLICATE` and the solution-defined test list catch the simple cases only.
- Nothing survives a build, and no build sees another student's code. Files that an agent holds during a build are in a directory of its own, which it empties when it starts.

This is the same position as Artemis without Ares. For exams or high stakes, staff should review the code.

## 9. EduIDE

### 9.1 What EduIDE 3.2 offers

| Way in | Usable for us |
|---|---|
| Deep link to the landing page | Yes. This is what Artemis uses (Docs `docs/developer/platform/external-integration.md:18`, `:26`) |
| `POST /api/v1/sessions` with a user's OIDC token (CP `api/openapi/v1.yaml:71-107`) | Not from our frontend: the service sends no CORS headers. From our backend only if the client that obtained the token is in `oidc.clientIDs`, because the service checks `azp` (CP `internal/auth/auth.go:125-132`). Possible later; the credential would then not pass through the browser |

There is no launch with a service credential: the owner of a session is always the user of the OIDC token.

### 9.2 The launch contract

```
https://<eduide host>/?appDef=<template>&title=<title>&persistence=volume
    #gitUri=https%3A%2F%2Fgit%3A<token>%40<core host>%2Fgit%2F<exerciseKey>%2F<slug>.git
```

One line, no space. Build both parts with URL encoding of the values.

| Part | Rule | Source |
|---|---|---|
| `appDef` (query) | Name of an `IDETemplate`. A known name starts at once, without a click; an unknown one shows an error | CP `landing-page/src/launch.ts:14-29`, `App.tsx:128-154` |
| `title` (query) | Optional, at most 200 characters | CP `launch.ts:77-81`, `api/openapi/v1.yaml` `Display` |
| `persistence` (query) | `volume` or `none`; ignored when the template does not allow it | CP `launch.ts:72-76` |
| `gitUri` (**fragment**) | Repository URL with user info. The landing page moves it to `sessionStorage` before the login and removes it from the address bar | CP `landing-page/src/artemisToken.ts:21-63`, `:82-92` |
| `gitRef` (query) | Do not use: the chart's templates do not accept `GIT_REF`, so the page drops it | CP `launch.ts:54-67`, Helm `charts/eduide/templates/ide-templates.yaml:27-41` |
| `artemisUrl`, `artemisToken` | Not sent. Both keys are optional | CP `launch.ts:56-67`, Helm `ide-templates.yaml:29-30` |

What then happens:

1. The landing page signs the student in at Keycloak and sends `POST /sessions` with `data.GIT_URI`. It skips the git preflight for a URL with credentials (CP `App.tsx:86-98`).
2. The service checks `GIT_URI`: `https`, host in `allowedHosts` (host name only, the port is ignored), user info only with `allowCredentials`, at most 2048 characters (CP `internal/httpapi/validate.go:132-151`). `GIT_USER` and `GIT_MAIL` come from the OIDC token, never from us.
3. The value goes through a Secret and the agent into the pod. The `eduide-session` extension offers it to Scorpio under `dataBridge.getEnv` (Scorpio `src/theia/env-strategy.ts:54-60`).
4. Scorpio waits for `GIT_URI`, `TEMPLATE` or `THEIA`, and explicitly not for `ARTEMIS_URL` (Scorpio `src/theia/env-parsing.ts:107-117`). It clones into an empty workspace and sets `origin` to the URL **with** the token (`src/participation/cloning.service.ts:130-136`, `:193-195`), so `git push` works without a question.
5. The push reaches our git server like any other push. EduIDE has no callback; the MEITREX page shows the build through its subscription.

The browser opens the window first and sets the address after `startIdeSession` answers, or popup blockers stop it (Artemis `src/main/webapp/app/programming/shared/services/theia.service.ts:31-62`). Set `opener = null`.

### 9.3 Artemis assumptions and how we deal with them

| Assumption | Effect | Our answer |
|---|---|---|
| Templates `java-17`, `python`, … use the `-artemis` images with the Artemis extension (Helm `charts/eduide/values.yaml:73-111`) | A view that asks for an Artemis login | Use the `*-standalone` templates. They also contain Scorpio and `eduide-session` (Docs `docs/developer/projects/eduide.md:15-30`) |
| `GIT_URI` with credentials is refused by default; the docs say to allow it only for templates that Artemis opens (Helm `values.yaml:59-61`) | Launch fails with "must be an https URL without credentials" | The EduIDE admin sets `gitUriAllowCredentials: true` on the templates we use. It is a per-template value and not tied to Artemis |
| Scorpio's error texts say "start the exercise again from Artemis" unless `GIT_SOURCE=external` (Scorpio `src/theia/theia.ts:137-147`). Neither the landing page nor the chart passes `GIT_SOURCE` | Wrong wording after a failed clone | **Not solvable from our side.** Explain it in the student help; offer a patch upstream |
| The Artemis extension has the submit button and shows results | None in the standalone edition | Students commit and push in Source Control or the terminal and see results in MEITREX. The exercise page says so |
| At level Beginner, Source Control and terminal are hidden; without a file students start at Expert (Docs `docs/instructor/course-evaluation/customizable-features.md:36-62`) | A beginner could not hand in | Our language templates contain `.vscode/eduide.json` with `{"level": "advanced"}` |
| Scorpio offers to run `./gradlew` of the repository to warm up; it asks first by default | A question that students do not expect | Our Java template has no wrapper in the student tree, so nothing is asked |

### 9.4 Consequences for tokens and sessions

- The token stays in `.git/config` on the workspace volume (known limitation, Scorpio `README_THEIA.md:27`). So an `IDE` token covers **one student repository**, expires after 30 days and can be revoked. It gives no API access.
- For a temporary session the launch key is a hash of the launch data including the token (CP `internal/httpapi/launch.go:316-332`). A new token per click would start a new session each time and hit the limit of 3 per user. Therefore we hand out the same `IDE` token while it is valid.
- For a saved workspace the key ignores user info (`launch.go:290-300`), so the same repository opens the same workspace. We default to `volume`, because a temporary session loses work that was not pushed. The price: such sessions always start cold and use one of 20 volumes per user.
- A launch that finds a running session does not deliver a new token. After a revocation the student must end the session first.
- If a student reopens a workspace from the landing page, no launch data is sent (CP `App.tsx:159-168`) and the old token in `.git/config` is used. After it expired: launch from MEITREX again.

### 9.5 What the installation must provide

- EduIDE 3.x with images 3.x. Envoy Gateway, cert-manager, three host names, a CNI that enforces NetworkPolicies, two Keycloak clients (public for the landing page, confidential for the gateway). Two charts: `eduide-cluster` once per cluster, `eduide` once per installation (Docs `docs/admins/install/`).
- `config.allowedHosts` contains our core host.
- The same Keycloak realm as MEITREX, so students are signed in already. With a foreign installation they need an account there; cloning still works, because our token carries the identity. The pusher is always taken from the token, never from the commit author.
- **Our host must be reachable from session pods.** Their egress excludes all private ranges (CP `charts/eduide-control-plane/values.yaml:189-196`). If our ingress resolves to a private address, the EduIDE admin has to replace the rules with `networkPolicy.sessionEgress` (default rules plus our address) or take the range out of `sessionEgressDeny`; the first opens less.
- **A publicly trusted certificate.** We found no setting for a private CA in session pods; only the git-proxy has one, and that supports GitHub and GitLab only.
- Git accounts (the credential-free alternative in EduIDE) support only the types `github` and `gitlab`, so our git server cannot use them.

### 9.6 Deleting the data of a user

MEITREX cannot do it. EduIDE lets only the owner delete sessions and workspaces, with their own OIDC token (CP `api/openapi/v1.yaml`, `DELETE /workspaces/{name}`); the admin API is read-only (tag `admin`). Rights in the Kubernetes namespace of EduIDE would reach the data of all its users, so MEITREX does not ask for them. What MEITREX does is delete the tokens, so a workspace can no longer read or push.

EduIDE deletes a saved workspace itself 14 days after its last use plus 24 hours (CP `internal/config/config.go`, `workspaces.retention` and `grace`). If that is too late, or the installation keeps them longer, its operator deletes them. The owner is the user name, unless `oidc.userClaim` says otherwise, so **note the user name before the account is deleted**:

```bash
owner=$(printf %s '<user name>' | sha256sum | cut -c1-40)
kubectl -n <namespace of EduIDE> delete idesessions,ideworkspaces -l "eduide.github.io/owner-hash=$owner"
```

Workspaces without this label (imported ones) have to be found by `spec.owner`. A connected git account is a Secret with the same label; EduIDE's documentation (`docs/admins/platform/git-accounts.md`) says how to revoke it. Read from the code of EduIDE, not tried.

### 9.7 Switches

`ideAvailable` = deployment (`eduide.enabled`) AND admin setting AND `exercise.eduide` AND a template is mapped. With the deployment switch off, the admin setting and the exercise option are not shown and `startIdeSession` fails with `FEATURE_DISABLED`. `gitCredential` works independently of all of them, subject to `local_clone`.

We integrate by link and Helm only. No EduIDE code (EPL-2.0) is copied.

## 10. Interaction with other modules

| Module | Interaction |
|---|---|
| assignment | `createProgrammingAssessment` creates the content through `ContentApi` and the assignment through `AssignmentApi.createCodeAssignment`. Credits go to `AssignmentApi.upsertCodeGrading`, always the value that the student may see. Commit, build state and repository are in this module's own types |
| content | `startProgrammingExercise` requires that the content is available to the student |
| progress | `ContentProgressedEvent`, see 6.3 |
| tutor | `StudentCodeSubmittedEvent` for each student submission: only `assignment_paths`, text files up to 100 KiB, 1 MiB in total. `ProgrammingApi.visibleResult` gives what the student may see of the result that counts |
| search | The problem statement, from the release date on. Never test names or the solution |

## 11. Configuration

Dots and hyphens of a property become `_`.

Core, prefix `MEITREX_PROGRAMMING_`:

| Variable | Default | Meaning |
|---|---|---|
| `ENABLED` | `true` | `false`: no git server, no agents, no programming exercises |
| `PUBLIC_URL` | `http://localhost:8080` | Base of clone URLs, without a trailing slash. EduIDE needs `https` |
| `REPOSITORIES_PATH` | `data/git` | Volume for the bare repositories |
| `TOKEN_KEY` | none | **Secret.** Base64 of at least 32 random bytes. Without it tokens die with every restart. A new value invalidates all tokens |
| `AGENT_SECRET` | none | **Secret**, shared with the agents. Without it no agent can sign in |
| `TEMPLATES_DIR` | none | Directory with more language templates |
| `STUDENT_QUOTA_MB` | `1024` | Space for all repositories of one student |
| `BUILDS_ALLOW_EGRESS` | `false` | Builds may use the internet, if the admin setting and the agent agree |
| `BUILDS_ALLOWED_IMAGES` | empty: any | Prefixes of allowed images, separated by commas |
| `BUILDS_LEASE_SECONDS`, `BUILDS_CLAIM_WAIT_SECONDS` | `60`, `20` | Rarely changed |
| `EDUIDE_ENABLED`, `EDUIDE_URL` | `false`, empty | Address of the landing page. If enabled, the core starts only with an address and an `https` `PUBLIC_URL` |
| `EDUIDE_PERSISTENCE` | `volume` | `volume` or `none` |
| `EDUIDE_TEMPLATES_<ID>` | from the language template | EduIDE template, for example `EDUIDE_TEMPLATES_JAVAGRADLE=java-25-standalone` |

Agent, prefix `MEITREX_AGENT_`:

| Variable | Default | Meaning |
|---|---|---|
| `CORE_URL` | `http://localhost:8080` | Address of the core inside the deployment |
| `SECRET` | none | The same value as the core's `AGENT_SECRET` |
| `NAME` | host name | Must be stable and unique: an agent removes only leftovers of its own name |
| `SLOTS` | `2` | Builds at the same time |
| `EXECUTOR` | `docker` | `docker` or `kubernetes` |
| `ALLOW_EGRESS` | `false` | |
| `WORKSPACE_MB`, `PIDS_LIMIT`, `PULL_TIMEOUT_SECONDS` | `1024`, `512`, `300` | Limits per build |
| `DOCKER_RUNTIME` | none | For example `runsc` |
| `DOCKER_EGRESS_NETWORK` | none | Required with `ALLOW_EGRESS`. From Docker's own `bridge` builds reach the host and its local network, so create a network whose firewall rules prevent that |
| `KUBERNETES_NAMESPACE` | `meitrex-builds` | Holds nothing but builds |
| `KUBERNETES_HELPER_IMAGE` | `busybox:1.37` | |
| `KUBERNETES_RUNTIME_CLASS_NAME`, `KUBERNETES_IMAGE_PULL_SECRETS`, `KUBERNETES_NODESELECTOR_<LABEL>` (no underscore inside) | none | |
| `KUBERNETES_NETWORK_PROBE` | `true` | See 8.3 |

The agent finds Docker through `DOCKER_HOST` or the local socket. It listens on port 8090: `/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/prometheus`.

Admin settings: `programming.enabled` and `programming.ide.enabled` (a course can switch them off, not on), `programming.languages`, `programming.builds.internet`, `.max_seconds`, `.max_memory`, `.max_cpu`, `.log_days`.

What a deployment must provide:

- Route `/git` to the core with request bodies of 110 MiB, no buffering and 300 s read timeout. Do not route `/internal`.
- One core replica, strategy `Recreate`, because the volume is `ReadWriteOnce`.
- Build namespace with Pod Security `restricted`, a NetworkPolicy that denies everything, and, if used, one for `egress` that allows DNS and the internet without private ranges.
- The build images, published from `backend/build-agent/images/build.sh`.
- Compose: the agent with the Docker socket. EduIDE needs Kubernetes and is not part of our chart: CRDs, Envoy Gateway and the three host names belong to the cluster admin. Section 9.5 says what its installation needs.
- Back up the git volume and the database together.

## 12. Licences

- Files ported closely from Artemis carry this header, and the file with the acknowledgements lists them: `Adapted from Artemis (https://github.com/ls1intum/Artemis), Copyright (c) 2026 TUM Applied Education Technologies, MIT License`, followed by the MIT permission notice. So far: the tree check in `git/PushChecks.kt`. Structure without code: the git servlet and the split build pod.
- Libraries: JGit (EDL 1.0), docker-java and fabric8 (Apache-2.0). Ares only if a course adds it.
- EduIDE (EPL-2.0) and Scorpio (MIT) are used as running systems and credited as integrations.

## 13. Open risks

| Risk | Plan |
|---|---|
| The launch in 9.2 is derived from code and docs. Nobody has opened a non-Artemis exercise with credentials on a standalone template yet | Test against a real installation before we advertise it |
| EduIDE changes the link. It has no version, and credentials in the fragment are described for Artemis only | The URL is built in one class with a test; ask EduIDE to document the non-Artemis case |
| Student code reads tests or forges results (8.4) | Documented for staff; Ares for Java |
| Core is one replica; a deployment interrupts git and builds for a moment | Jobs survive in Postgres, agents retry |
| The Kubernetes executor has run only against a simulated API | Try it in a cluster with an enforcing network plugin; the probe refuses the others |
| Packs with very many small objects have not been tried | Pack size, quota, timeout and memory of the core bound them |
| Load at a deadline: one push is one JVM build, 10 to 60 s | `SUPERSEDED`, more agents or slots, queue position in the UI |
| Docker socket in compose | Documented; separate host for real use |
