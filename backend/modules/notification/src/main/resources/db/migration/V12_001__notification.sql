create schema if not exists notification;

create table notification.notification (
    id          uuid        not null primary key, -- id of the event, so a repeated delivery is recognised
    course_id   uuid,                             -- null if it belongs to no course
    title       text        not null,
    description text        not null,
    href        text        not null,
    created_at  timestamptz not null
);
create index notification_created_idx on notification.notification (created_at);

create index notification_course_idx on notification.notification (course_id);

create table notification.recipient (
    user_id         uuid not null,
    notification_id uuid not null references notification.notification on delete cascade,
    read_at         timestamptz,
    primary key (user_id, notification_id)
);
create index recipient_notification_idx on notification.recipient (notification_id);
create index recipient_unread_idx on notification.recipient (user_id) where read_at is null;
