create table platform.setting (
    scope      uuid        not null, -- course id, or the zero uuid for the whole installation
    key        text        not null,
    value      jsonb       not null,
    updated_at timestamptz not null default now(),
    primary key (scope, key)
);

-- Spring Modulith's event publication registry, structure version 2
create table platform.event_publication (
    id                     uuid        not null primary key,
    listener_id            text        not null,
    event_type             text        not null,
    serialized_event       text        not null,
    publication_date       timestamptz not null,
    completion_date        timestamptz,
    status                 text,
    completion_attempts    int,
    last_resubmission_date timestamptz
);
create index event_publication_serialized_event_hash_idx on platform.event_publication using hash (serialized_event);
create index event_publication_by_completion_date_idx on platform.event_publication (completion_date);
