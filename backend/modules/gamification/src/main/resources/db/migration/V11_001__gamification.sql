create schema if not exists gamification;

create table gamification.player (
    user_id uuid primary key,
    xp integer not null check (xp >= 0),
    coins integer not null check (coins >= 0)
);

-- events that have been counted for a user, so that a repeated one is not counted again
create table gamification.processed_event (
    user_id uuid not null,
    event varchar(120) not null,
    -- null for what is paid once over all courses
    course_id uuid,
    primary key (user_id, event)
);
create index on gamification.processed_event (course_id);

-- how much of what is limited per day a user has done on the last day they did it
create table gamification.daily_amount (
    user_id uuid not null,
    kind varchar(255) not null,
    day date not null,
    amount integer not null,
    primary key (user_id, kind)
);

-- the best result of a user in each quiz, from 0 to 1
create table gamification.quiz_best (
    user_id uuid not null,
    content_id uuid not null,
    course_id uuid not null,
    score double precision not null,
    primary key (user_id, content_id)
);
create index on gamification.quiz_best (course_id);

create table gamification.player_item (
    id uuid primary key,
    user_id uuid not null,
    item_id uuid not null,
    equipped boolean not null,
    obtained_at timestamp(6) with time zone not null,
    unique (user_id, item_id)
);

create table gamification.achievement_progress (
    id uuid primary key,
    user_id uuid not null,
    course_id uuid not null,
    achievement varchar(255) not null,
    tier integer not null,
    counts integer array not null,
    started_at timestamp(6) with time zone not null,
    completed_at timestamp(6) with time zone,
    unique (user_id, course_id, achievement, tier)
);
create index on gamification.achievement_progress (course_id);

create table gamification.quest_set (
    id uuid primary key,
    user_id uuid not null,
    course_id uuid not null,
    for_day date not null,
    reward_multiplier double precision not null,
    unique (user_id, course_id)
);
create index on gamification.quest_set (course_id);

create table gamification.quest (
    id uuid primary key,
    quest_set_id uuid not null references gamification.quest_set on delete cascade,
    position integer not null,
    name text not null,
    description text not null,
    goal_type varchar(255) not null,
    required_count integer not null,
    target_id uuid,
    reward_points integer not null,
    completed_count integer not null,
    completed_at timestamp(6) with time zone
);
create index on gamification.quest (quest_set_id);

create table gamification.login_streak (
    id uuid primary key,
    user_id uuid not null,
    course_id uuid not null,
    days integer not null,
    last_day date not null,
    unique (user_id, course_id)
);
create index on gamification.login_streak (course_id);

create table gamification.leaderboard_score (
    id uuid primary key,
    course_id uuid not null,
    period varchar(255) not null,
    start_date date not null,
    user_id uuid not null,
    score double precision not null,
    unique (course_id, period, start_date, user_id)
);
create index on gamification.leaderboard_score (course_id, period, start_date, score);

create table gamification.player_type (
    user_id uuid primary key,
    skipped boolean not null
);

create table gamification.player_type_score (
    user_id uuid not null references gamification.player_type on delete cascade,
    type varchar(255) not null,
    percentage double precision not null,
    primary key (user_id, type)
);

create table gamification.category_profile (
    user_id uuid primary key
);

create table gamification.category_score (
    user_id uuid not null references gamification.category_profile on delete cascade,
    category varchar(255) not null,
    score double precision not null,
    adjusted_at timestamp(6) with time zone not null,
    feedback_after_days integer not null,
    primary key (user_id, category)
);

create table gamification.recommendation (
    id uuid primary key,
    user_id uuid not null,
    course_id uuid not null,
    purpose varchar(255) not null,
    widgets varchar(255) array not null,
    widgets_chosen_at timestamp(6) with time zone,
    unique (user_id, course_id, purpose)
);
create index on gamification.recommendation (course_id);

create table gamification.recommendation_count (
    recommendation_id uuid not null references gamification.recommendation on delete cascade,
    category varchar(255) not null,
    count integer not null,
    primary key (recommendation_id, category)
);

create table gamification.widget_settings (
    user_id uuid primary key,
    number_of_recommendations integer not null,
    refresh_interval integer not null
);

create table gamification.tutor_message (
    user_id uuid not null,
    course_id uuid not null,
    text text not null,
    -- fingerprint of the activities the message is about
    activity uuid not null,
    created_at timestamp(6) with time zone not null,
    primary key (user_id, course_id)
);
create index on gamification.tutor_message (course_id);

-- minutes of a video, pages of a document
create table gamification.media_length (
    media_record_id uuid primary key,
    units integer not null
);
