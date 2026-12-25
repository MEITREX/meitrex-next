create schema if not exists course;

create table course.course (
    id            uuid          not null primary key,
    title         varchar(255)  not null,
    description   varchar(3000) not null,
    start_date    timestamptz   not null,
    end_date      timestamptz   not null,
    published     boolean       not null,
    start_year    int,
    year_division varchar(20)
);

create table course.chapter (
    id                   uuid          not null primary key,
    course_id            uuid          not null references course.course on delete cascade,
    title                varchar(255)  not null,
    description          varchar(3000) not null,
    number               int           not null,
    start_date           timestamptz   not null,
    end_date             timestamptz   not null,
    suggested_start_date timestamptz,
    suggested_end_date   timestamptz,
    start_announced      boolean       not null
);
create index chapter_course_idx on course.chapter (course_id, number);
-- what the chapter announcer looks for every few minutes
create index chapter_start_pending_idx on course.chapter (start_date) where not start_announced;

-- the primary key serves the look-up by user that every request makes
create table course.membership (
    user_id   uuid        not null,
    course_id uuid        not null references course.course on delete cascade,
    role      varchar(20) not null,
    -- what an administrator typed to add the person, until the person opens the course; null for those who joined themselves
    added_as  text,
    primary key (user_id, course_id)
);
create index membership_course_idx on course.membership (course_id);

-- who left a course, until what they did there is deleted; a member is never in here
create table course.former_member (
    user_id   uuid        not null,
    course_id uuid        not null references course.course on delete cascade,
    left_at   timestamptz not null,
    primary key (user_id, course_id)
);
create index former_member_course_idx on course.former_member (course_id, left_at);
