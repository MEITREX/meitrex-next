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
| Test sandbox | Container isolation, and inside of it what the language offers: Ares (TUM, in-JVM sandbox) for Java, a process of its own for pytest results | See the limits in section 8.4 |
| Hidden tests | They lie in one directory of the tests repository and are not part of any student build before the release | What runs next to the student's code can be read by it, so hiding only the result is not enough (section 5.3) |
| Signs of a forged result | Staff see them, credits stay as they are | None of them proves intent, and a wrong accusation costs more than a look at the code |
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
- `build_job.config` is a snapshot of image, phases, limits, the directory of hidden tests and which tests the build runs (section 5.3).
- `exercise.hidden_tests` is that directory. `test_case.held_back` says that the test lies in it, `result.held_back` that the build ran without it. `result.suspicions` is JSON (section 6.4).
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

The student view never carries: `suspicions`, names or counts of `NEVER` tests, names of unreleased tests, full credits before the release, the staff log, `setup`, the problem statement before the release date.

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
- Lifetimes: `CLONE` 180 days, `STAFF` 90 days, `IDE` 30 days (`git.student-token-days` and so on). A valid token with at least 48 h left is handed out again instead of a new one.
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
- pack at most 100 MiB, object 20 MiB, file 10 MiB, tree at most 20 000 entries, depth 100, total 200 MiB (tests and solution 500 MiB), 120 s timeout. These are defaults: the file is the setting `programming.repositories.max_file_mb`, an object may have twice that, and the rest is `meitrex.programming.git`;
- the tests repository must not contain a top-level `assignment` entry.

One push at a time per repository and per student (`409` otherwise), or two parallel pushes could both be the last one that the policy allows, or both use the last space.

**Rate.** A participation may hand in at most `programming.repositories.pushes_per_day` times in 24 hours and `.pushes_per_minute` times in a minute; a push over the rate is refused in the pre-receive hook with a message that says to wait or try tomorrow, so it leaves no commit behind and never a half-built hand-in. The defaults (300 and 10) are far above honest work, also for a quick correction just before the due date, and only stop a script that pushes in a loop.

**Build requests.** `requestProgrammingBuild` never makes a hand-in of the copy of the template that a student starts with, whoever asks, because it could be the only one that the policy allows. It builds only what was pushed: a push whose build was not recorded (4.5) becomes the hand-in that it is, for the student only while the push window is open. "Build all again" takes only hand-ins that have a result.

**Space.** All repositories of a student together may take `programming.repositories.student_mb`, a staff repository `.staff_mb` (1 GiB each). The filter refuses a push without room before JGit reads anything, and the pack may not be larger than the room that is left. JGit stores a pack before the hook runs, so if the push does not move `main`, the core deletes the new pack files at once. Artemis uses a quarantine for this (`PushQuarantine.java`, `QuarantinedReceivePack.java`). A nightly garbage collection packs the rest; it skips a repository that receives a push.

### 4.5 After a push

The post-receive hook updates `head_sha` and, in one transaction:

| Repository | Effect |
|---|---|
| student | insert `submission` and `build_job` (priority 10); older `QUEUED` jobs of the participation become `SUPERSEDED` |
| template, solution | insert `submission` and `build_job` (priority 5) |
| tests | jobs for solution and template with the new `tests_sha`; the UI offers "rebuild all" and does not start it |

The list of tests comes from the solution, and its build takes longest. So two builds are repeated by themselves (`GradingService.grade`): one with the new tests that ended before that of the solution, because the new tests are missing in its result, and one of a student that had started with the old tests and ended after it. Each comes to an end, because afterwards every test has an outcome.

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
  G-->>A: zip (tests at root, assignment/), before the release without hidden tests
  A->>C: create, copy input, run phases without network
  loop every 15 s
    A->>G: POST /jobs/{id}/heartbeat {phase}
    G-->>A: continue or cancel
  end
  A->>C: stop all processes, collect result files, delete
  A->>A: parse JUnit XML with limits
  opt solution of an exercise with hidden tests
    A->>C: build again without them, compare the names
  end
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

Agents claim with `for update skip locked`, lowest priority number first, then the oldest: builds of staff (5), pushes of students (10), "build all again" (50). Every fifth claim of a core takes a waiting "build all again" first, so a long queue of pushes slows it down but does not stop it.

### 5.3 Hidden tests

An exercise with a due date can name a directory of the tests repository, `hiddenTests`; the templates bring one. Until `results_released_at` is set, its tests are **held back**. Without a due date there is no moment to run them, so nothing is held back.

| Build | Tests | Result |
|---|---|---|
| solution | the agent builds twice, with all tests and without the directory | The difference in names is the list of held-back tests |
| template | all | Only staff see it |
| student, before the release | the directory is not in the zip | Held-back tests are `HELD_BACK`, credits count them as failed |
| counted submission, at the release | all | Only outcomes of held-back tests are taken; what students have seen already stays, also if the build fails now |
| everything after the release | all | as usual |

- The second solution build also proves that the visible tests do not need anything in the directory. If they do, the solution build fails and its log says so, before any student is affected.
- A held-back test cannot be `ALWAYS`: that would show a result which does not exist. `ALWAYS` turns into `AFTER_DUE_DATE`, and `updateProgrammingTestCases` refuses it.
- The release is the minute job of section 6.3. It first queues a build for every counted submission that lacks an outcome, and sets `results_released_at` when none is left. Pages that are open hear of it through one more message about each counted submission, although its build does not change. A submission that did not build before is not tried again. One whose build ends with `ERROR` is tried again every hour, and **the release waits for it**: nobody loses credits because of a broken agent. Staff can repeat it at once with `requestProgrammingBuild`, also if it is not the newest hand-in.
- If staff give up the directory or the due date, or move a test out of the directory and show it, the counted submissions are built again for the missing outcomes. A minute job (`completeResults`) does this too, for builds that failed or were running at that moment.
- `build_job.config` names the tests that a build lacks. So a test that is moved while a student's build runs is `HELD_BACK` there and not failed. `maxCredits` leaves out what is `HELD_BACK` in this very result.

A hidden test outside of the directory works as before: its result is hidden, but the code runs next to it and can read it.

## 6. Grading rules

### 6.1 Test cases

- The list comes from the **solution build**. New names are added with weight 1 and `ALWAYS`. Before the release they are `AFTER_DUE_DATE` if they are held back, or if the exercise has a hidden test outside of the directory: then a new one may be another of that kind, until staff decide. Names that are gone become `active = false` and keep weight and visibility in case they come back. Names that only appear in a student build are ignored, so a student cannot add tests.
- An active test that a student build did not report is `NOT_RUN` and counts as failed.
- The same name reported twice in one build is `DUPLICATE` and counts as failed. (Artemis sets the whole score to 0.)
- A test that was not part of the build is `HELD_BACK` (section 5.3).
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
- `LATEST` counts the last graded submission inside the window, `BEST` the one with the highest `final`. Before the release `BEST` chooses by the credits that students see, or the choice would tell them about hidden tests. Afterwards only results of complete builds compete: with held-back tests that is the submission chosen before, and what staff rebuild later. A push after the window is refused, so every stored submission is in time.
- Weights, visibility and `total_credits` can change later: results are recomputed from `test_result`, without a build, and the gradings with them. Penalties are absolute credits and keep their size.
- `NEVER` tests are run and stored, count for nothing and are visible to staff only.

### 6.3 Release and progress

- An exercise keeps results closed while **any** of its tests is `AFTER_DUE_DATE` and unreleased, also one that is missing at present. Otherwise a tests repository that is broken for a moment would open everything.
- `AFTER_DUE_DATE` results are released for everybody at `max(due_date, every due_date_override)`, not per student: otherwise a student without an extension could pass the details on. A minute job sets `results_released_at` once no job of the exercise is open any more and all held-back tests have run (section 5.3). An exercise with such tests needs a due date.
- The module writes the `Grading` row through `AssignmentApi.upsertCodeGrading` after every counted result: `achieved_credits` = the value the student may see. Students read `getGradingsForAssignment`, so writing `credits_full` before the release would leak it.
- `ContentProgressedEvent` (type `PROGRAMMING`, `correctness` = final / credits, `success` = correctness ≥ `requiredPercentage`, default 0.5, `responses` = one per `item_id` with the weighted share of its tests):
  - exercise **without** `AFTER_DUE_DATE` tests: published when the share of the counted credits changes, so other total credits alone publish nothing;
  - exercise **with** them: published once, at the release.
- After `results_released_at` is set, extensions and a later due date are refused, and no test can be set to `AFTER_DUE_DATE`.
- Reason: the progress log is append-only and one success marks content as learned for good (`UserProgressDataMapper.isLearned`), so a provisional success could not be taken back. Consequence: such an exercise blocks the next stage until the release if it is required content. The editor warns about this.

### 6.4 Signs of a forged result

`grading/Suspicions.kt` looks at every result. Staff see the signs as sentences (`ProgrammingResult.suspicions`), students get an empty list. No credits change.

| Sign | When |
|---|---|
| Test program failed | Exit code not 0, although every expected test passed and none failed |
| Unknown tests | Passed tests that the solution does not have |
| Two results | One name with several results, one of them passed |
| Hidden tests | Passed tests that were not part of this build |
| Too many results | More files or tests than the limits of 8.3 allow. None is used |
| Results changed | Exit code 100, see 8.4 |
| Results blocked | Exit code 200, see 8.4 |

Against false alarms: whatever the solution's own build does is normal for the exercise and is taken off. Names are compared only if both builds used the same commit of the tests. Missing tests are no sign, because honest code that ends the program, loops, recurses or runs out of memory leaves them out; `DockerBuildTest` checks this for every template.

## 7. Language templates

Resources in the module, `programming/templates/<id>/`: `template.yaml` plus the trees `template/`, `solution/`, `tests/`. A template is data; adding a language needs no code. An admin may point `meitrex.programming.templates-dir` at a directory with more.

| Id | Phases | Notes |
|---|---|---|
| `java-gradle` | `compile`: `gradle --offline compileJava`, `compile-tests`: `compileTestJava`, `test`: `test` | `gradle` of the image, never `./gradlew`. Libraries from the image through `GRADLE_RO_DEP_CACHE` |
| `java-maven` | `compile`: `mvn -o compile`, `compile-tests`: `test-compile`, `test`: `test` | Libraries from the image: `maven.repo.local.tail` in `MAVEN_ARGS` |
| `python-pytest` | `python3 -m compileall`, `python3 -P -m pytest tests --junitxml=results/tests.xml` | Tests and student code run in a worker (pytest-xdist); `conftest.py` in the main process ends it before results are written. Only the worker has `assignment/src` on its path, so a student file named `pytest.py` is not picked up |
| `generic` | one phase, entered by staff | Any image with `sh`, `tar`, `find`, `sort` and `head` that writes JUnit XML. The example runs the program, ends all of its processes, and only then writes results |

Hidden tests are in `test/hidden` (Java), `tests/hidden` (Python) and `hidden` (generic), each with one example. The Java templates use Ares: `policy.yaml` allows student code nothing but computing, the `compile-tests` phase refuses test classes without its annotations, and student classes outside of the package `exercise` are not accepted.

Compiler errors of the tests quote test code. So students see the output of `compile` (`studentLog`), and of `compile-tests` only the fixed text in `studentMessage`. A failed phase with neither says that its output is for lecturers. What tests print is not written to the result files, because it would make them too large.

File and directory names that start with `dot_` stand for names with a leading dot.

**No network means that dependencies come from the image.** This is the biggest practical difference from Artemis, where builds have network by default. A course with other libraries builds its own image (`backend/build-agent/images/README.md`), or the admin allows `EGRESS`.

Workspace layout, which the build files of the tests repository rely on:

```
/workspace/              content of the tests repository (build.gradle, pom.xml, pytest.ini, tests),
                         in student builds before the release without the directory of hidden tests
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
- **Probe**: many clusters accept a NetworkPolicy and do not enforce it. At start and every hour the Kubernetes agent runs a pod that tries to connect to the core and to the Kubernetes API. If a connection works, or the image has no `nc` to try it with, the agent is not ready and claims nothing. (Idea: `A:buildagent/service/BuildContainerIsolationProbe.java`, which only reports.)
- The Docker socket gives the agent control of the host. For more than a demo, run the agent on its own machine or against rootless Docker.
- Images: optional allowlist of prefixes `builds.allowed-images`; empty means any image that course admins enter.

**Result files**, treated as hostile, parsed in the agent:
- only regular files from the tar, matching `resultPaths` (`[A-Za-z0-9_*./-]+`, no `..`); names are never used as paths;
- at most 200 files, 25 MiB in total, 5 000 tests, 5 000 characters per message, XML depth 50. Long messages are cut and `truncated` is set; with too many files or tests **none** is used (`tooManyResults`), or a flood of files could push the real ones out;
- names with a line break are left out: the list of names goes to `tar`, which would read the second line as a name or option of its own;
- StAX with `SUPPORT_DTD = false` and `IS_SUPPORTING_EXTERNAL_ENTITIES = false`; a document with a DOCTYPE is refused;
- a cut archive or a document that is not well-formed gives the tests read so far, never an error of the agent.

### 8.4 What isolation does not give

Tests call the student's code directly, so in Java and Python both run in one process. What follows from that:

| | Java (Ares) | Python | Generic |
|---|---|---|---|
| Writing or replacing result files | prevented | prevented: the worker is dead before results are written | prevented: the program is dead before results are written |
| Changing the test program | prevented in all attempts of `DockerBuildTest` | possible, **marked** | not applicable, the program is a process of its own |
| Keeping results from being written | prevented | build fails, marked | build fails, marked |
| Reading visible tests | prevented | possible | possible: `/input` has the same owner |
| Reading hidden tests before the release | impossible, they are not there | impossible | impossible |

- **Control test (Python).** At the end the worker sends one failure through the same hooks as every real one. If it comes out as passed, somebody has changed pytest, and `conftest.py` ends with 100. It is no test of its own, prints nothing and is on no list.
- **What leaves no trace.** Code that makes the comparison in a test true, for example an object that is equal to everything, gives an honest pytest a passed test. Only the test can prevent it, by checking the type of what it gets. Code written against the control test itself would not be marked either. So a result without a mark is no proof.
- **Visible tests can be read**, and an exception can carry their source to the student in the message. Nothing in them is secret; solutions and hidden tests are not in the build.
- At the release, hidden tests run next to code that was handed in before, when it is too late to use what it reads.
- Exit codes from 128 on mean that a signal ended the test program. Then the results are not used.
- Nothing survives a build, and no build sees another student's code. Files that an agent holds during a build are in a directory of its own, which it empties when it starts.

**Why there is no real separation.** It would need the tests and the student's code in two processes with two users:

- The container has no capability to change users (`cap-drop ALL`, `no-new-privileges`), and an `exec` in Kubernetes cannot choose one. Giving that back weakens the isolation which protects everybody else.
- A second container would work, but tests could then only talk to the code through a protocol. Every test that calls a method and compares an object would have to be rewritten, in every language.
- Taking the tests away while the program runs (generic) needs the agent to act in the middle of a phase, in both executors.

An exercise that needs separation can have it: a program that reads input and writes output, as in the generic template, is judged by a script that it cannot reach. For exams or high stakes, staff should review the code.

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
| `GIT_MAX_PUSH_MB`, `GIT_PUSH_MEMORY_MB`, `GIT_MAX_FILES`, `GIT_MAX_CONTENT_MB`, `GIT_MAX_STAFF_CONTENT_MB`, `GIT_TIMEOUT` | `100`, `200`, `20000`, `200`, `500`, `120s` | Limits for a push that protect the process, see 4.4 |
| `GIT_STUDENT_TOKEN_DAYS`, `GIT_STAFF_TOKEN_DAYS`, `GIT_IDE_TOKEN_DAYS` | `180`, `90`, `30` | Lifetimes of new tokens, see 4.2 |
| `BUILDS_ALLOW_EGRESS` | `false` | Builds may use the internet, if the admin setting and the agent agree |
| `BUILDS_ALLOWED_IMAGES` | empty: any | Prefixes of allowed images, separated by commas |
| `BUILDS_LEASE_SECONDS`, `BUILDS_CLAIM_WAIT_SECONDS` | `60`, `20` | Rarely changed |
| `BUILDS_STUDENT_LOG_KB`, `BUILDS_STAFF_LOG_KB` | `256`, `2048` | Longer build logs are shown without their beginning |
| `EDUIDE_ENABLED`, `EDUIDE_URL` | `false`, empty | Address of the landing page. If enabled, the core starts only with an `https` address (or `http://localhost` for development) and an `https` `PUBLIC_URL` |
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
| `WORKSPACE_MB`, `PIDS_LIMIT`, `PULL_TIMEOUT_SECONDS` | `1024`, `512`, `300` | Limits per build; a pull over its time is stopped |
| `MAX_LOG_KB`, `MAX_RESULTS_MB`, `MAX_RESULT_FILES` | `1024`, `25`, `200` | What is kept of the log and the test results of a build |
| `IMAGE_RETENTION_HOURS` | `24` | Docker: an image the agent pulled and has not used for this long is removed; images it did not pull are left. An empty volume with labels marks each pulled image, so a restarted or new agent of the same name still knows them; the time then starts again |
| `DOCKER_RUNTIME` | none | For example `runsc` |
| `DOCKER_EGRESS_NETWORK` | none | Required with `ALLOW_EGRESS`. From Docker's own `bridge` builds reach the host and its local network, so create a network whose firewall rules prevent that |
| `KUBERNETES_NAMESPACE` | `meitrex-builds` | Holds nothing but builds |
| `KUBERNETES_HELPER_IMAGE` | `busybox:1.38.0@sha256:850f8d5d…` | Any image with sh, tar, head and nc, pinned by digest |
| `KUBERNETES_RUNTIME_CLASS_NAME`, `KUBERNETES_IMAGE_PULL_SECRETS`, `KUBERNETES_NODESELECTOR_<LABEL>` (no underscore inside) | none | |
| `KUBERNETES_NETWORK_PROBE` | `true` | See 8.3 |

The agent finds Docker through `DOCKER_HOST` or the local socket. It listens on port 8090: `/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/prometheus`.

Admin settings: `programming.enabled` and `programming.ide.enabled` (a course can switch them off, not on), `programming.languages`, `programming.builds.internet`, `.max_seconds`, `.max_memory`, `.max_cpu`, `.log_days`, `.kept_logs` (logs only for this many newest hand-ins of each participation and for its best one; results stay), `programming.repositories.pushes_per_minute`, `.pushes_per_day`, `.student_mb`, `.staff_mb`, `.max_file_mb`.

What a deployment must provide:

- Route `/git` to the core with request bodies of 110 MiB, no buffering and 300 s read timeout. Do not route `/internal`.
- One core replica, strategy `Recreate`, because the volume is `ReadWriteOnce`.
- Build namespace with Pod Security `restricted`, a NetworkPolicy that denies everything, and, if used, one for `egress` that allows DNS and the internet without private ranges.
- The build images, published from `backend/build-agent/images/build.sh`.
- Compose: the agent with the Docker socket. EduIDE needs Kubernetes and is not part of our chart: CRDs, Envoy Gateway and the three host names belong to the cluster admin. Section 9.5 says what its installation needs.
- Back up the git volume and the database together.

## 12. Licences

- Files ported closely from Artemis carry this header, and the file with the acknowledgements lists them: `Adapted from Artemis (https://github.com/ls1intum/Artemis), Copyright (c) 2026 TUM Applied Education Technologies, MIT License`, followed by the MIT permission notice. So far: the tree check in `git/PushChecks.kt`. Structure without code: the git servlet and the split build pod.
- Libraries: JGit (EDL 1.0), docker-java and fabric8 (Apache-2.0). Ares (MIT) is in the Java build image and used by the Java templates.
- EduIDE (EPL-2.0) and Scorpio (MIT) are used as running systems and credited as integrations.

## 13. Open risks

| Risk | Plan |
|---|---|
| The launch in 9.2 is derived from code and docs. Nobody has opened a non-Artemis exercise with credentials on a standalone template yet | Test against a real installation before we advertise it |
| EduIDE changes the link. It has no version, and credentials in the fragment are described for Artemis only | The URL is built in one class with a test; ask EduIDE to document the non-Artemis case |
| Student code forges results (8.4) | Ares for Java; marks for staff in all languages; Python code that leaves no trace remains, so staff review what matters |
| Student code reads visible tests (8.4) | Hidden tests are not in the build before the release (5.3) |
| Hidden tests turn out wrong only at the release | They run against the solution with every change and block the start until they pass; staff can change them and rebuild |
| At the release one build per student is queued at once | Priority below pushes, more agents or slots; results appear when the last one is done |
| A build that always ends with `ERROR` holds the release back | Tried again every hour; staff see the error at the submission |
| Core is one replica; a deployment interrupts git and builds for a moment | Jobs survive in Postgres, agents retry |
| The Kubernetes executor has run only against a simulated API | Try it in a cluster with an enforcing network plugin; the probe refuses the others |
| Packs with very many small objects have not been tried | Pack size, quota, timeout and memory of the core bound them |
| Load at a deadline: one push is one JVM build, 10 to 60 s | `SUPERSEDED`, more agents or slots, queue position in the UI |
| Docker socket in compose | Documented; separate host for real use |
