create schema if not exists media;

-- media records

create table media.media_record (
    id                uuid         not null primary key,
    name              varchar(255) not null,
    creator_id        uuid         not null,
    type              text         not null,
    created_at        timestamptz  not null,
    file_key          text,
    file_etag         text,
    file_size         bigint,
    file_content_type text,
    pdf_stored        boolean      not null,
    page_count        int,
    duration_seconds  real
);
create index on media.media_record (creator_id);

create table media.media_record_course (
    media_record_id uuid not null references media.media_record on delete cascade,
    course_id       uuid not null,
    primary key (media_record_id, course_id)
);
create index on media.media_record_course (course_id);

create table media.media_record_content (
    media_record_id uuid not null references media.media_record on delete cascade,
    content_id      uuid not null,
    primary key (media_record_id, content_id)
);
create index on media.media_record_content (content_id);

-- media records in the texts of an assessment, such as a picture in a question; as_of: of the text, not of the row

create table media.embedded_files (
    content_id       uuid        not null primary key,
    media_record_ids uuid[]      not null,
    as_of            timestamptz not null
);
create index on media.embedded_files using gin (media_record_ids);

-- files a course has been told about (due_at is null) or will be, once a content with them is open

create table media.material_notice (
    media_record_id uuid not null references media.media_record on delete cascade,
    course_id       uuid not null,
    due_at          timestamptz,
    primary key (media_record_id, course_id)
);
create index on media.material_notice (due_at) where due_at is not null;

create table media.media_record_progress (
    media_record_id uuid        not null references media.media_record on delete cascade,
    user_id         uuid        not null,
    worked_on_at    timestamptz not null,
    primary key (user_id, media_record_id)
);
create index on media.media_record_progress (media_record_id);

-- contents of which a user has worked on every record, so that this is announced once
create table media.finished_content (
    content_id uuid not null,
    user_id    uuid not null,
    primary key (content_id, user_id)
);

-- upload addresses that were handed out and whose files are looked for in the object store; file_id may be gone already

create table media.pending_upload (
    object_key    text        not null primary key,
    file_id       uuid        not null,
    kind          text        not null,
    -- a student who hands in; limits how many addresses one person has at a time
    owner_id      uuid,
    started_at    timestamptz not null,
    next_check_at timestamptz not null,
    attempts      int         not null default 0,
    -- the version that was accepted; null while the upload is awaited
    etag          text
);
create index on media.pending_upload (file_id);
create unique index on media.pending_upload (file_id) where etag is null;
create index on media.pending_upload (next_check_at);
create index on media.pending_upload (owner_id) where owner_id is not null;

-- objects to delete from the store once they are due

create table media.disposal (
    bucket     text        not null,
    object_key text        not null,
    due_at     timestamptz not null,
    primary key (bucket, object_key)
);
create index on media.disposal (due_at);

-- forum

create table media.forum (
    id        uuid not null primary key,
    course_id uuid not null unique
);

create table media.forum_thread (
    id                 uuid         not null primary key,
    forum_id           uuid         not null references media.forum on delete cascade,
    kind               text         not null,
    title              varchar(255) not null,
    created_at         timestamptz  not null,
    selected_answer_id uuid,
    content_id         uuid,
    time_stamp_seconds int,
    page_number        int
);
create index on media.forum_thread (forum_id, created_at);
create index on media.forum_thread (content_id);

create table media.forum_post (
    id           uuid        not null primary key,
    thread_id    uuid        not null references media.forum_thread on delete cascade,
    author_id    uuid        not null,
    pseudonym    uuid,
    content      text        not null,
    opening      boolean     not null,
    reference_id uuid,
    created_at   timestamptz not null,
    edited       boolean     not null
);
create index on media.forum_post (thread_id, created_at);
create index on media.forum_post (author_id, created_at);
create unique index on media.forum_post (thread_id) where opening;

alter table media.forum_thread add foreign key (selected_answer_id) references media.forum_post on delete set null;
create index on media.forum_thread (selected_answer_id);

create table media.forum_vote (
    post_id uuid    not null references media.forum_post on delete cascade,
    user_id uuid    not null,
    up      boolean not null,
    primary key (post_id, user_id)
);

-- who was told of a post, so that nobody hears of it twice
create table media.forum_notice (
    post_id uuid not null references media.forum_post on delete cascade,
    user_id uuid not null,
    primary key (post_id, user_id)
);
create index on media.forum_notice (user_id);

-- submission exercises

create table media.submission_exercise (
    assessment_id uuid        not null primary key,
    course_id     uuid        not null,
    end_date      timestamptz not null
);
create index on media.submission_exercise (course_id);

create table media.submission_task (
    item_id     uuid not null primary key,
    exercise_id uuid not null references media.submission_exercise on delete cascade,
    name        text not null,
    number      int  not null,
    max_score   int  not null
);
create index on media.submission_task (exercise_id);

create table media.submission_solution (
    id              uuid        not null primary key,
    exercise_id     uuid        not null references media.submission_exercise on delete cascade,
    user_id         uuid        not null,
    user_name       text        not null,
    first_name      text        not null,
    last_name       text        not null,
    created_at      timestamptz not null,
    submission_date timestamptz,
    status          text        not null
);
create index on media.submission_solution (exercise_id, user_id);

create table media.submission_score (
    solution_id uuid not null references media.submission_solution on delete cascade,
    item_id     uuid not null references media.submission_task on delete cascade,
    score       int  not null,
    primary key (solution_id, item_id)
);
create index on media.submission_score (item_id);

create table media.submission_file (
    id          uuid         not null primary key,
    name        varchar(255) not null,
    uploader_id uuid         not null,
    exercise_id uuid references media.submission_exercise on delete cascade,
    solution_id uuid references media.submission_solution on delete cascade,
    created_at  timestamptz  not null,
    -- in bytes; what was said beforehand until the file has arrived
    size        bigint       not null,
    object_key  text,
    check (num_nonnulls(exercise_id, solution_id) = 1)
);
create index on media.submission_file (exercise_id);
create index on media.submission_file (solution_id);
