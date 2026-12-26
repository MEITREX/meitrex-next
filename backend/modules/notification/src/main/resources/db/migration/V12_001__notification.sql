create schema if not exists notification;

create table notification.notification (
    id           uuid        not null primary key, -- id of the event, so a repeated delivery is recognised
    course_id    uuid,                             -- null if it belongs to no course
    source       text        not null,
    object_id    uuid,                             -- the post or content it is about
    merge_key    uuid        not null,             -- unread ones with the same key and source are shown as one; otherwise the id
    title        text        not null,
    merged_title text,                             -- if several are shown as one; "#" stands for their number
    description  text        not null,
    href         text        not null,
    created_at   timestamptz not null
);
create index notification_created_idx on notification.notification (created_at);

create index notification_course_idx on notification.notification (course_id);
create index notification_object_idx on notification.notification (object_id);
create index notification_merge_idx on notification.notification (merge_key);

create table notification.recipient (
    user_id         uuid not null,
    notification_id uuid not null references notification.notification on delete cascade,
    read_at         timestamptz, -- the same for all that were read as one
    primary key (user_id, notification_id)
);
create index recipient_notification_idx on notification.recipient (notification_id);
create index recipient_unread_idx on notification.recipient (user_id) where read_at is null;

-- for notifications that arrive after they were withdrawn; kept for some days
create table notification.withdrawal (
    key          uuid        not null primary key, -- the object, or made from object and user: see NotificationRepository
    withdrawn_at timestamptz not null
);
