create schema if not exists ai;
-- public, because every connection has it in its search path
create extension if not exists vector with schema public;
create extension if not exists pg_trgm with schema public;

-- documents and search ------------------------------------------------------------------------------------------------

create table ai.source (                      -- one per media record or assessment, with the same id
    id                 uuid        not null primary key,
    kind               text        not null check (kind in ('MEDIA_RECORD', 'ASSESSMENT')),
    name               text        not null default '',
    course_ids         uuid[]      not null default '{}', -- also courses of contents it is linked to; decide whether models may see it
    generation         int         not null default 0, -- generation of the visible segments, 0 while there are none
    object_version     text,                           -- ETag of the file the visible segments come from
    pending_generation int,                            -- extracted completely, not visible yet
    pending_version    text,
    extract_again      boolean     not null default false, -- even if the file has not changed
    media_type         text,
    page_count         int,
    duration_seconds   real,
    language           text,
    summary            text[]      not null default '{}',
    tags               text[]      not null default '{}',
    captions_vtt       text,
    warnings           text[]      not null default '{}',
    processed_with     text,                           -- the models of the last run, see Retries.setup
    updated_at         timestamptz not null default now()
);

create table ai.segment (
    id              uuid    not null primary key,
    source_id       uuid    not null references ai.source on delete cascade,
    generation      int     not null,
    position        int     not null, -- page from 0, or running number
    start_seconds   real,             -- null for pages
    end_seconds     real,
    title           text,
    body            text    not null default '',
    screen_text     text    not null default '',
    thumbnail_key   text,
    image_key       text,             -- picture that still has to be read by the vision model
    visual_features bytea,            -- opaque, from docproc
    chunked         boolean not null default false,
    unique (source_id, generation, position)
);

-- What full text search sees of a text. Postgres takes TCP/IP for a file name and Node.js for a host, and has no idea of C++:
-- such words are split, and kept whole without their separators as well.
create function ai.searchable(input text) returns text language sql immutable parallel safe as $$
    with named as (select regexp_replace(regexp_replace(input, '([[:alpha:]])\+\+', '\1plusplus ', 'g'), '\m([[:alpha:]])#(?![[:alnum:]])', '\1sharp ', 'g') as text)
    select regexp_replace(translate(text, '/\_@<>&=~', '         '), '(?<![0-9])\.|\.(?![0-9])', ' ', 'g') || ' ' ||
           coalesce((select string_agg(regexp_replace(found[1], '[/._]', '', 'g'), ' ')
                     from regexp_matches(text, '[[:alnum:]]+(?:[/._][[:alnum:]]+)+', 'g') as found where found[1] ~ '[[:alpha:]]'), '')
    from named
$$;

-- Small letters without umlauts, to find words in compounds.
create function ai.fold(input text) returns text language sql immutable parallel safe as $$
    select translate(replace(lower(input), 'ß', 'ss'), 'äöü', 'aou')
$$;

create table ai.chunk (
    id         bigint generated always as identity primary key,
    segment_id uuid not null references ai.segment on delete cascade,
    source_id  uuid not null,
    position   int  not null,
    text       text not null,
    tsv        tsvector generated always as (to_tsvector('german', ai.searchable(text)) || to_tsvector('english', ai.searchable(text))) stored
);
create index chunk_tsv on ai.chunk using gin (tsv);
create index chunk_fold on ai.chunk using gin (ai.fold(text) gin_trgm_ops);
create index chunk_source on ai.chunk (source_id);
create index chunk_segment on ai.chunk (segment_id);

create table ai.segment_link (
    content_id  uuid not null,
    segment1_id uuid not null references ai.segment on delete cascade,
    segment2_id uuid not null references ai.segment on delete cascade,
    score       int  not null,
    primary key (content_id, segment1_id, segment2_id)
);
create index segment_link_1 on ai.segment_link (segment1_id);
create index segment_link_2 on ai.segment_link (segment2_id);

create table ai.audio_chunk (                 -- keeps finished transcripts over a retry
    source_id     uuid    not null references ai.source on delete cascade,
    generation    int     not null,
    position      int     not null,
    start_seconds real    not null,
    end_seconds   real    not null,
    silent        boolean not null,
    object_key    text,
    transcript    jsonb,                      -- [{start, end, text}], times within the file
    primary key (source_id, generation, position)
);

create table ai.embedding_space (
    id         int generated always as identity primary key,
    model      text        not null,
    dimensions int         not null,
    state      text        not null check (state in ('BUILDING', 'ACTIVE')),
    created_at timestamptz not null default now()
);
create unique index embedding_space_state on ai.embedding_space (state);

create table ai.chunk_embedding (             -- no vector index: exact search is fast enough, see docs/design
    space_id  int     not null references ai.embedding_space on delete cascade,
    chunk_id  bigint  not null references ai.chunk on delete cascade,
    source_id uuid    not null,
    embedding halfvec,                        -- null if the model refuses the text
    refused   int     not null default 0,
    refused_at timestamptz,
    primary key (space_id, chunk_id)
);
alter table ai.chunk_embedding alter column embedding set storage plain;
create index chunk_embedding_source on ai.chunk_embedding (space_id, source_id);
create index chunk_embedding_chunk on ai.chunk_embedding (chunk_id);

-- The words of a question as a query: without the stop words of either language, each word in both stems, any may match.
create function ai.search_words(input text) returns table (word text) language sql stable as $$
    select distinct lower(t.token) from ts_parse('default', ai.searchable(input)) t where t.tokid in (1, 2, 3, 9, 10, 11, 15, 16, 17, 20, 21, 22)
$$;

create function ai.search_query(input text) returns tsquery language sql stable as $$
    with stems as (select ts_lexize('german_stem', word) as de, ts_lexize('english_stem', word) as en from ai.search_words(input))
    select to_tsquery('simple', string_agg(distinct quote_literal(lexeme), ' | '))
    from stems, lateral unnest(de || en) as lexeme
    where de <> '{}' and en <> '{}'
$$;

-- German writes compounds as one word: finds those that begin or end with a word of the question. For ai.fold.
create function ai.compound_pattern(input text) returns text language sql stable as $$
    with stems as (select distinct ai.fold(lexeme) as stem from ai.search_words(input), lateral unnest(ts_lexize('german_stem', word)) as lexeme
                   where ts_lexize('english_stem', word) <> '{}')
    select '\m(' || string_agg(stem, '|') || ')|(' || string_agg(stem, '|') || ')(e|en|er|ern|es|n|s)?\M'
    from stems where stem ~ '^[[:alpha:]]{4,}$'
$$;

-- Files that nothing refers to any more. They are deleted later, outside of the transaction that gave them up.
create table ai.disposal (
    object_key text        not null primary key,
    at         timestamptz not null default now()
);

-- work queue ---------------------------------------------------------------------------------------------------------

create table ai.job (
    id           uuid        not null primary key,
    kind         text        not null,
    subject_id   uuid        not null,
    payload      jsonb       not null default '{}',
    state        text        not null default 'QUEUED' check (state in ('QUEUED', 'RUNNING', 'DONE', 'FAILED')),
    stage        text,
    priority     int         not null,
    attempt      int         not null default 0,
    run_after    timestamptz not null default now(),
    lease_token  uuid,
    lease_until  timestamptz,
    rerun        boolean     not null default false,
    error_code   text,
    error_detail text,
    created_at   timestamptz not null default now(),
    finished_at  timestamptz
);
create unique index job_open on ai.job (kind, subject_id) where state in ('QUEUED', 'RUNNING');
create index job_subject on ai.job (subject_id);
create index job_next on ai.job (priority, created_at) where state in ('QUEUED', 'RUNNING');

-- tutor --------------------------------------------------------------------------------------------------------------

create table ai.chat (
    id            uuid        not null primary key,
    user_id       uuid        not null,
    course_id     uuid,
    title         text,
    legacy        boolean     not null default false, -- the hidden chat behind the mutation sendMessage
    summary       text,
    summary_until int         not null default 0,     -- turns up to this position are in the summary
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now()
);
create index chat_user on ai.chat (user_id, updated_at desc);
create unique index chat_legacy on ai.chat (user_id, course_id) nulls not distinct where legacy;

create table ai.chat_turn (
    id             uuid        not null primary key,
    chat_id        uuid        not null references ai.chat on delete cascade,
    user_id        uuid        not null,
    position       int         not null,
    question       text        not null,
    answer         text,
    status         text        not null check (status in ('RUNNING', 'COMPLETED', 'STOPPED', 'FAILED')),
    error          text,
    truncated      boolean     not null default false, -- the model reached its longest answer
    steps          jsonb       not null default '[]',
    category       text,
    stop_requested boolean     not null default false,
    heartbeat_at   timestamptz not null default now(),
    created_at     timestamptz not null default now(),
    finished_at    timestamptz,
    unique (chat_id, position)
);
create unique index chat_turn_running on ai.chat_turn (chat_id) where status = 'RUNNING';
create index chat_turn_user on ai.chat_turn (user_id, created_at);

create table ai.chat_source (                 -- what [S1], [S2] ... stand for; numbers never change within a chat
    chat_id        uuid not null references ai.chat on delete cascade,
    number         int  not null,
    source_id      uuid not null,
    position       int  not null,
    start_seconds  real,
    end_seconds    real,
    object_version text,
    title          text,
    primary key (chat_id, number)
);
create unique index chat_source_place on ai.chat_source (chat_id, source_id, position, object_version) nulls not distinct;

create table ai.citation (
    turn_id uuid not null references ai.chat_turn on delete cascade,
    ordinal int  not null,
    number  int  not null,
    claim   text not null,
    quote   text not null,
    verdict text not null,
    primary key (turn_id, ordinal)
);

create table ai.proactive_feedback (
    id            uuid             not null primary key,
    user_id       uuid             not null,
    assessment_id uuid             not null,
    feedback_text text             not null,
    correctness   double precision not null,
    success       boolean          not null,
    created_at    timestamptz      not null default now(),
    delivered_at  timestamptz
);
create index proactive_feedback_user on ai.proactive_feedback (user_id, created_at desc);

create table ai.student_code (                -- the latest submission only
    student_id    uuid        not null,
    assignment_id uuid        not null,
    course_id     uuid        not null,
    commit_sha    text        not null,
    files         jsonb       not null,
    submitted_at  timestamptz not null,
    primary key (student_id, assignment_id)
);

create table ai.usage (                       -- never holds text
    id                bigint generated always as identity primary key,
    at                timestamptz not null default now(),
    user_id           uuid,                    -- for a day, which the limit per person looks at
    course_id         uuid,
    task              text        not null,
    role              text        not null,
    model             text        not null,
    prompt_tokens     int,
    completion_tokens int,
    estimated         boolean     not null default false, -- from characters, because the gateway did not report them
    duration_ms       int         not null,
    outcome           text        not null
);
create index usage_user on ai.usage (user_id, at);
-- for the sums over a day, which then need not read the table
create index usage_at on ai.usage (at) include (prompt_tokens, completion_tokens);
create index usage_course on ai.usage (course_id, at) include (prompt_tokens, completion_tokens);

create table ai.activity (                    -- what counts towards the limits of a user; survives the deletion of chats
    id              uuid        not null primary key,
    user_id         uuid        not null,
    kind            text        not null,
    reserved_tokens int         not null,     -- until the calls are in ai.usage; for LEFT_COURSE what was used there
    subject_id      uuid,                     -- the file that was processed again
    at              timestamptz not null default now()
);
create index activity_user on ai.activity (user_id, at);
create index activity_subject on ai.activity (subject_id, at) where subject_id is not null;
