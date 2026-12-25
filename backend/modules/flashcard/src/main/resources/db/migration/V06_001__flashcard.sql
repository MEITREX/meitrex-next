create schema if not exists flashcard;

create table flashcard.flashcard_set (
    assessment_id uuid not null primary key,
    course_id     uuid not null
);
create index flashcard_set_course_idx on flashcard.flashcard_set (course_id);

create table flashcard.flashcard (
    item_id  uuid  not null primary key,
    set_id   uuid  not null references flashcard.flashcard_set on delete cascade,
    position int   not null,
    sides    jsonb not null
);
create index flashcard_set_idx on flashcard.flashcard (set_id, position);

create table flashcard.flashcard_progress (
    flashcard_id      uuid        not null references flashcard.flashcard on delete cascade,
    user_id           uuid        not null,
    last_learned      timestamptz not null,
    last_successful   boolean     not null,
    learning_interval int         not null, -- days
    next_learn        timestamptz not null,
    round             int         not null,
    was_due           boolean     not null, -- or new, when it was learned in that round
    primary key (flashcard_id, user_id)
);
create index flashcard_progress_due_idx on flashcard.flashcard_progress (user_id, next_learn);

create table flashcard.flashcard_set_progress (
    set_id  uuid not null references flashcard.flashcard_set on delete cascade,
    user_id uuid not null,
    round   int  not null,
    day     date not null default current_date, -- of the last finished round
    rounds_of_day int not null default 0,
    primary key (set_id, user_id)
);
create index flashcard_set_progress_user_idx on flashcard.flashcard_set_progress (user_id);
