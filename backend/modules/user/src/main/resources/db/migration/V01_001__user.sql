create schema if not exists "user";

-- everybody the platform may have data of
create table "user".account (
    id               uuid primary key,
    first_seen       date not null,
    last_seen        date,        -- null: only added to a course, never signed in
    missing_since    date,        -- the account does not exist in Keycloak any more
    deleted_at       timestamptz, -- the data is being deleted; the row stays for a day and refuses the user until then
    keycloak_account text not null default 'KEPT' -- KEPT, TO_DELETE or DELETED; matters once deleted_at is set
);
create index account_deleted_at_idx on "user".account (deleted_at) where deleted_at is not null;
create index account_missing_since_idx on "user".account (missing_since) where missing_since is not null;

-- only users who have chosen a nickname
create table "user".nickname (
    id       uuid primary key,
    nickname text not null,
    look     text not null unique -- the same for names that cannot be told apart, see lookOf() in Nicknames.kt
);
-- small and capital letters can look like different letters, as in Greek
create unique index nickname_unique_idx on "user".nickname (lower(nickname));

-- what a user has chosen; null: the default of the installation
create table "user".preferences (
    id                  uuid primary key,
    gamification        text,
    notify_gamification boolean,
    notify_lecture      boolean,
    notify_mention      boolean,
    notify_reply        boolean,
    notify_grade        boolean
);
