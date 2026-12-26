create schema if not exists programming;

create table programming.exercise (
    assessment_id       uuid primary key,
    course_id           uuid             not null,
    exercise_key        text             not null unique,
    short_name          text             not null,
    language_template   text             not null,
    problem_statement   text             not null,
    total_credits       double precision not null check (total_credits > 0),
    release_date        timestamptz,
    due_date            timestamptz,
    scoring             text             not null,
    policy              text             not null,
    policy_limit        int,
    policy_penalty      double precision,
    build_image         text             not null,
    build_phases        text             not null,
    assignment_paths    text             not null,
    -- directory of the tests repository that builds of students get only at the release of the results
    hidden_tests        text,
    network             text             not null,
    timeout_seconds     int              not null,
    cpu_millis          int              not null,
    memory_mb           int              not null,
    local_clone         boolean          not null,
    eduide              boolean          not null,
    eduide_template     text,
    ready               boolean          not null,
    statement_published boolean          not null,
    -- members were told about the exercise
    announced           boolean          not null default false,
    results_released_at timestamptz,
    check (local_clone or eduide),
    check (policy = 'NONE' or policy_limit > 0)
);
create index on programming.exercise (course_id);

create table programming.repository (
    id          uuid primary key,
    exercise_id uuid not null references programming.exercise on delete cascade,
    kind        text not null,
    slug        text not null,
    head_sha    text not null,
    unique (exercise_id, slug)
);
create unique index on programming.repository (exercise_id, kind) where kind <> 'STUDENT';

-- Files on the volume take no part in transactions. What is listed here and has no row in "repository" is deleted from it.
create table programming.repository_removal (
    repository_id uuid primary key,
    due_at        timestamptz not null
);

create table programming.participation (
    id                   uuid primary key,
    exercise_id          uuid        not null references programming.exercise on delete cascade,
    user_id              uuid        not null,
    repository_id        uuid        not null unique references programming.repository on delete cascade,
    due_date_override    timestamptz,
    started_at           timestamptz not null,
    reported_credits     double precision,
    progress_correctness double precision,
    unique (exercise_id, user_id)
);
create index on programming.participation (user_id);

create table programming.git_token (
    id            text primary key,
    user_id       uuid        not null,
    exercise_id   uuid        not null references programming.exercise on delete cascade,
    repository_id uuid references programming.repository on delete cascade,
    purpose       text        not null,
    expires_at    timestamptz not null,
    revoked_at    timestamptz
);
create index on programming.git_token (user_id, exercise_id);
create index on programming.git_token (exercise_id);
create index on programming.git_token (repository_id);

create table programming.submission (
    id               uuid primary key,
    repository_id    uuid        not null references programming.repository on delete cascade,
    participation_id uuid references programming.participation on delete cascade,
    commit_sha       text        not null,
    pushed_by        uuid        not null,
    pushed_at        timestamptz not null,
    job_id           uuid        not null,
    result_id        uuid,
    unique (repository_id, commit_sha)
);
create index on programming.submission (participation_id, pushed_at);

create table programming.build_job (
    id            uuid primary key,
    submission_id uuid        not null references programming.submission on delete cascade,
    tests_sha     text        not null,
    state         text        not null,
    priority      int         not null,
    attempt       int         not null default 0,
    config        text        not null,
    phase         text,
    agent         text,
    lease_hash    text,
    lease_until   timestamptz,
    queued_at     timestamptz not null,
    started_at    timestamptz,
    finished_at   timestamptz,
    error         text
);
create index on programming.build_job (submission_id);
create index on programming.build_job (priority, queued_at) where state = 'QUEUED';
create index on programming.build_job (lease_until) where state = 'RUNNING';

create table programming.test_case (
    id           uuid primary key,
    exercise_id  uuid             not null references programming.exercise on delete cascade,
    name         text             not null,
    display_name text,
    weight       double precision not null check (weight >= 0),
    visibility   text             not null,
    item_id      uuid,
    active       boolean          not null,
    -- lies in the directory for hidden tests
    held_back    boolean          not null default false,
    unique (exercise_id, name)
);

create table programming.result (
    id              uuid primary key,
    submission_id   uuid             not null references programming.submission on delete cascade,
    job_id          uuid             not null unique references programming.build_job on delete cascade,
    build_failed    boolean          not null,
    credits_visible double precision not null default 0,
    credits_full    double precision not null default 0,
    penalty         double precision not null default 0,
    graded_at       timestamptz      not null,
    -- hidden tests were left out of the build
    held_back       boolean          not null default false,
    -- JSON: why the result may be manipulated; null: nothing unusual
    suspicions      text
);
create index on programming.result (submission_id);

create table programming.test_result (
    result_id    uuid not null references programming.result on delete cascade,
    test_case_id uuid not null references programming.test_case on delete cascade,
    outcome      text not null,
    message      text,
    duration_ms  int,
    primary key (result_id, test_case_id)
);
create index on programming.test_result (test_case_id);
create index on programming.test_result (test_case_id) where outcome = 'HELD_BACK';

create table programming.build_log (
    job_id   uuid not null references programming.build_job on delete cascade,
    audience text not null,
    content  text not null,
    primary key (job_id, audience)
);
