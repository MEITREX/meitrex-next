import { NotificationsAddedSubscription } from "@/__generated__/NotificationsAddedSubscription.graphql";
import { NotificationsDeleteAllMutation } from "@/__generated__/NotificationsDeleteAllMutation.graphql";
import { NotificationsDeleteOneMutation } from "@/__generated__/NotificationsDeleteOneMutation.graphql";
import { NotificationsMarkAllReadMutation } from "@/__generated__/NotificationsMarkAllReadMutation.graphql";
import { NotificationsMarkOneReadMutation } from "@/__generated__/NotificationsMarkOneReadMutation.graphql";
import {
  NotificationsQuery,
  NotificationsQuery$data,
} from "@/__generated__/NotificationsQuery.graphql";
import { dispatch } from "@/src/bus";
import { onReconnect } from "@/src/RelayEnvironment";
import {
  DeleteOutlined,
  DoneOutlined,
  NotificationsNoneOutlined,
} from "@mui/icons-material";
import { Badge, Button, IconButton, Popover, Tooltip } from "@mui/material";
import dayjs from "dayjs";
import relativeTime from "dayjs/plugin/relativeTime";
import { Link } from "@/src/navigation";
import { useEffect, useMemo, useState } from "react";
import {
  graphql,
  useLazyLoadQuery,
  useMutation,
  useSubscription,
} from "react-relay";
import type { GraphQLSubscriptionConfig } from "relay-runtime";

dayjs.extend(relativeTime);

type Notification =
  NotificationsQuery$data["currentUserInfo"]["notifications"][number];

/** Bell with the unread count; opens the list of notifications. */
export function Notifications() {
  // Notifications sent while the connection was down do not arrive later.
  const [fetchKey, setFetchKey] = useState(0);
  useEffect(() => onReconnect(() => setFetchKey((old) => old + 1)), []);

  const { currentUserInfo } = useLazyLoadQuery<NotificationsQuery>(
    graphql`
      query NotificationsQuery {
        currentUserInfo {
          id
          notificationUnreadCount
          notifications {
            id
            title
            description
            href
            createdAt
            read
          }
        }
      }
    `,
    {},
    { fetchPolicy: "store-and-network", fetchKey },
  );
  const userId = currentUserInfo.id;

  // The server answers mutations with a count only, so the list lives here.
  const [source, setSource] = useState(currentUserInfo);
  const [notifications, setNotifications] = useState<readonly Notification[]>(
    currentUserInfo.notifications,
  );
  if (source !== currentUserInfo) {
    setSource(currentUserInfo);
    setNotifications(currentUserInfo.notifications);
  }

  useSubscription(
    useMemo<GraphQLSubscriptionConfig<NotificationsAddedSubscription>>(
      () => ({
        subscription: graphql`
          subscription NotificationsAddedSubscription($userId: UUID!) {
            notificationAdded(userId: $userId) {
              id
              title
              description
              href
              createdAt
              read
            }
          }
        `,
        variables: { userId },
        onNext: (response) => {
          const added = response?.notificationAdded;
          if (!added) return;
          setNotifications((old) => [added, ...old]);
          dispatch({ type: "notificationAdded" });
        },
      }),
      [userId],
    ),
  );

  const [markAllRead, isMarkingAll] =
    useMutation<NotificationsMarkAllReadMutation>(graphql`
      mutation NotificationsMarkAllReadMutation($userId: UUID!) {
        markAllRead(userId: $userId)
      }
    `);
  const [markOneRead] = useMutation<NotificationsMarkOneReadMutation>(graphql`
    mutation NotificationsMarkOneReadMutation(
      $userId: UUID!
      $notificationId: UUID!
    ) {
      markOneRead(userId: $userId, notificationId: $notificationId)
    }
  `);
  const [deleteAll] = useMutation<NotificationsDeleteAllMutation>(graphql`
    mutation NotificationsDeleteAllMutation($userId: UUID!) {
      deleteAllNotifications(userId: $userId)
    }
  `);
  const [deleteOne] = useMutation<NotificationsDeleteOneMutation>(graphql`
    mutation NotificationsDeleteOneMutation(
      $userId: UUID!
      $notificationId: UUID!
    ) {
      deleteOneNotification(userId: $userId, notificationId: $notificationId)
    }
  `);

  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  // The list is limited, so the server's count can be higher than what it
  // shows. Changes made here are known from the list.
  const unreadIn = (list: readonly Notification[]) =>
    list.filter(({ read }) => !read).length;
  const unreadCount =
    unreadIn(notifications) === 0
      ? 0
      : Math.max(
          0,
          source.notificationUnreadCount +
            unreadIn(notifications) -
            unreadIn(source.notifications),
        );

  function read(notification: Notification) {
    if (notification.read) return;
    markOneRead({
      variables: { userId, notificationId: notification.id },
      onCompleted: () =>
        setNotifications((old) =>
          old.map((other) =>
            other.id === notification.id ? { ...other, read: true } : other,
          ),
        ),
    });
  }

  function remove(notification: Notification) {
    setNotifications((old) => old.filter(({ id }) => id !== notification.id));
    deleteOne({ variables: { userId, notificationId: notification.id } });
  }

  return (
    <>
      <Tooltip title="Notifications">
        <IconButton
          aria-label={
            unreadCount > 0
              ? `Notifications, ${unreadCount} unread`
              : "Notifications"
          }
          aria-haspopup="dialog"
          onClick={(event) => setAnchor(event.currentTarget)}
        >
          <Badge badgeContent={unreadCount} color="error" max={99}>
            <NotificationsNoneOutlined />
          </Badge>
        </IconButton>
      </Tooltip>

      <Popover
        open={anchor !== null}
        anchorEl={anchor}
        onClose={() => setAnchor(null)}
        anchorOrigin={{ vertical: "bottom", horizontal: "left" }}
        transformOrigin={{ vertical: "top", horizontal: "left" }}
        slotProps={{
          paper: {
            role: "dialog",
            "aria-label": "Notifications",
            className: "flex w-[min(480px,calc(100vw-24px))] flex-col",
            sx: { maxHeight: "min(560px, 80dvh)" },
          },
        }}
      >
        <div className="flex flex-wrap items-center justify-between gap-x-2 border-b border-line px-4 py-2">
          <h2 className="text-base font-medium">Notifications</h2>
          {notifications.length > 0 && (
            <div className="flex">
              <Button
                variant="text"
                disabled={unreadCount === 0 || isMarkingAll}
                onClick={() =>
                  markAllRead({
                    variables: { userId },
                    onCompleted: () =>
                      setNotifications((old) =>
                        old.map((other) => ({ ...other, read: true })),
                      ),
                  })
                }
              >
                Mark all as read
              </Button>
              <Button
                variant="text"
                color="error"
                onClick={() => {
                  setNotifications([]);
                  deleteAll({ variables: { userId } });
                }}
              >
                Delete all
              </Button>
            </div>
          )}
        </div>

        {notifications.length === 0 ? (
          <p className="px-4 py-6 text-fg-muted">No notifications.</p>
        ) : (
          <ul className="overflow-y-auto">
            {notifications.map((notification) => (
              <li
                key={notification.id}
                className={`flex items-start gap-1 border-b border-line py-2 pr-2 pl-4 last:border-0 ${
                  notification.read ? "" : "bg-primary-soft"
                }`}
              >
                <NotificationText
                  notification={notification}
                  onOpen={() => {
                    read(notification);
                    setAnchor(null);
                  }}
                />
                {!notification.read && (
                  <Tooltip title="Mark as read">
                    <IconButton
                      aria-label={`Mark "${notification.title}" as read`}
                      onClick={() => read(notification)}
                    >
                      <DoneOutlined fontSize="small" />
                    </IconButton>
                  </Tooltip>
                )}
                <Tooltip title="Delete">
                  <IconButton
                    aria-label={`Delete "${notification.title}"`}
                    onClick={() => remove(notification)}
                  >
                    <DeleteOutlined fontSize="small" />
                  </IconButton>
                </Tooltip>
              </li>
            ))}
          </ul>
        )}
      </Popover>
    </>
  );
}

function NotificationText({
  notification: { title, description, href, createdAt, read },
  onOpen,
}: {
  notification: Notification;
  onOpen: () => void;
}) {
  const content = (
    <>
      <span className={`block ${read ? "" : "font-medium"}`}>{title}</span>
      <span className="block text-sm text-fg-muted">{description}</span>
      <span className="block text-[13px] text-fg-muted">
        {!read && <strong className="font-medium text-primary">New, </strong>}
        {dayjs(createdAt).fromNow()}
      </span>
    </>
  );

  return href ? (
    <Link
      href={href}
      onClick={onOpen}
      className="min-w-0 grow rounded-control py-1 wrap-anywhere"
    >
      {content}
    </Link>
  ) : (
    <div className="min-w-0 grow py-1 wrap-anywhere">{content}</div>
  );
}
