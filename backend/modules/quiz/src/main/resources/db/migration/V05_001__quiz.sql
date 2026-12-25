create schema if not exists quiz;

create table quiz.quiz (
    assessment_id                         uuid not null primary key,
    course_id                             uuid not null,
    required_correct_answers              int  not null,
    question_pooling_mode                 text not null,
    number_of_randomly_selected_questions int
);
create index quiz_course_idx on quiz.quiz (course_id);

create table quiz.question (
    item_id uuid  not null primary key,
    quiz_id uuid  not null references quiz.quiz on delete cascade,
    number  int   not null,
    body    jsonb not null,
    -- deferred, because switching two questions passes through a state with duplicates
    constraint question_number_unique unique (quiz_id, number) deferrable initially deferred
);

create table quiz.question_result (
    id          uuid        not null primary key,
    question_id uuid        not null references quiz.question on delete cascade,
    user_id     uuid        not null,
    correct     boolean     not null,
    used_hint   boolean     not null,
    answered_at timestamptz not null
);
create index question_result_question_idx on quiz.question_result (question_id);
create index question_result_user_idx on quiz.question_result (user_id, question_id);

-- how often a user has submitted a quiz on the last day of doing so
create table quiz.rounds_of_day (
    quiz_id uuid not null references quiz.quiz on delete cascade,
    user_id uuid not null,
    day     date not null default current_date,
    rounds  int  not null default 1,
    primary key (quiz_id, user_id)
);
create index rounds_of_day_user_idx on quiz.rounds_of_day (user_id);

-- what a student got from a RANDOM quiz and has not submitted yet
create table quiz.question_selection (
    quiz_id      uuid   not null references quiz.quiz on delete cascade,
    user_id      uuid   not null,
    question_ids uuid[] not null default '{}',
    primary key (quiz_id, user_id)
);
