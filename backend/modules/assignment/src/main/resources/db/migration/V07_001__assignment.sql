create schema if not exists assignment;

create table assignment.assignment (
    assessment_id       uuid primary key,
    course_id           uuid not null,
    assignment_type     text not null,
    total_credits       double precision not null,
    required_percentage double precision,
    date                timestamptz,
    description         text
);
create index on assignment.assignment (course_id);

create table assignment.exercise (
    item_id        uuid primary key,
    assessment_id  uuid             not null references assignment.assignment on delete cascade,
    position       int,
    total_credits  double precision not null,
    number         text,
    tutor_feedback text
);
create index on assignment.exercise (assessment_id);

create table assignment.subexercise (
    item_id        uuid primary key,
    exercise_id    uuid             not null references assignment.exercise on delete cascade,
    position       int,
    total_credits  double precision not null,
    number         text,
    tutor_feedback text
);
create index on assignment.subexercise (exercise_id);

create table assignment.grading (
    assessment_id       uuid    not null references assignment.assignment on delete cascade,
    student_id          uuid    not null,
    date                timestamptz,
    achieved_credits    double precision, -- null if there are exercises, see item_grading
    reported            uuid,             -- fingerprint of the result last reported as progress
    announced           uuid,             -- fingerprint of the points the student was last told about
    primary key (assessment_id, student_id)
);
create index on assignment.grading (student_id);

create table assignment.item_grading (
    assessment_id    uuid             not null,
    student_id       uuid             not null,
    item_id          uuid             not null, -- subexercise, or exercise without subexercises
    achieved_credits double precision not null,
    primary key (assessment_id, student_id, item_id),
    foreign key (assessment_id, student_id) references assignment.grading on delete cascade
);

create table assignment.uml_exercise (
    id                  uuid primary key,
    assessment_id       uuid             not null unique,
    course_id           uuid             not null,
    description         text             not null,
    show_solution       boolean          not null,
    total_points        int              not null,
    required_percentage double precision not null,
    grading_rules       text,
    diagram_code        text,
    semantic_model      text
);
create index on assignment.uml_exercise (course_id);

create table assignment.uml_submission (
    id          uuid primary key,
    exercise_id uuid not null references assignment.uml_exercise on delete cascade,
    student_id  uuid not null,
    unique (exercise_id, student_id)
);

create table assignment.uml_solution (
    id                   uuid primary key,
    submission_id        uuid not null references assignment.uml_submission on delete cascade,
    diagram_code         text not null,
    semantic_model       text,
    submitted_at         timestamptz,
    feedback_id          uuid,
    feedback_comment     text,
    feedback_points      int,
    feedback_tutor_id    uuid,
    feedback_differences text,
    feedback_provisional boolean, -- points of a model that do not count until a tutor confirms them
    feedback_withheld_comment text, -- what the model wrote, if the student gets another comment instead
    feedback_withheld_reason text
);
create index on assignment.uml_solution (submission_id);
create unique index uml_solution_one_draft on assignment.uml_solution (submission_id) where submitted_at is null;

-- see UmlEvaluationQueue
create table assignment.uml_evaluation_job (
    solution_id uuid primary key references assignment.uml_solution on delete cascade,
    status      text        not null,
    attempts    int         not null,
    claim       uuid,
    due_at      timestamptz not null -- when to start, or when the lease of a running evaluation ends
);
create index uml_evaluation_job_open on assignment.uml_evaluation_job (due_at) where status in ('ENQUEUED', 'PROCESSING');
