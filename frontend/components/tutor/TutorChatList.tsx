import type { TutorChatListDeleteMutation } from "@/__generated__/TutorChatListDeleteMutation.graphql";
import type { TutorChatListQuery } from "@/__generated__/TutorChatListQuery.graphql";
import type { TutorChatListRenameMutation } from "@/__generated__/TutorChatListRenameMutation.graphql";
import { formatDateTime } from "@/components/media/format";
import { toRequestError, useRequest } from "@/src/request";
import { AppDialog } from "@/components/ui/AppDialog";
import { EmptyState } from "@/components/ui/EmptyState";
import { useConfirmation } from "@/src/useConfirmation";
import type { OpenChat } from "@/stores/aiTutorStore";
import { ChatOutlined, MoreVert } from "@mui/icons-material";
import {
  Alert,
  Button,
  IconButton,
  Menu,
  MenuItem,
  TextField,
} from "@mui/material";
import { useState } from "react";
import toast from "react-hot-toast";
import { graphql, useLazyLoadQuery } from "react-relay";
import { useCourseTitles } from "./useCourseTitles";

type Chat = TutorChatListQuery["response"]["tutorChats"][number];

const FIRST = 30;
const MOST = 100;

/** All chats of the user, the latest first. */
export function TutorChatList({
  openChatId,
  onOpen,
  onDeleted,
}: {
  openChatId: string | null;
  onOpen: (chat: OpenChat) => void;
  onDeleted: (id: string) => void;
}) {
  const [first, setFirst] = useState(FIRST);
  const { tutorChats } = useLazyLoadQuery<TutorChatListQuery>(
    graphql`
      query TutorChatListQuery($first: Int!) {
        tutorChats(first: $first) {
          id
          courseId
          title
          updatedAt
        }
      }
    `,
    { first },
    { fetchPolicy: "network-only" },
  );
  // A deleted chat leaves a gap in the stored list.
  const chats = tutorChats.filter(Boolean);

  const courseTitles = useCourseTitles();
  const confirm = useConfirmation();
  const [renamed, setRenamed] = useState<Chat | null>(null);
  const [deleteChat] = useRequest<TutorChatListDeleteMutation>(graphql`
    mutation TutorChatListDeleteMutation($id: UUID!) {
      deleteTutorChat(id: $id)
    }
  `);

  async function handleDelete({ id, title }: Chat) {
    const isSure = await confirm({
      title: "Delete chat",
      confirmText: "Delete",
      severity: "error",
      message: `Delete “${title ?? "Untitled chat"}” with all its answers? This can't be undone.`,
    });
    if (!isSure) return;
    try {
      await deleteChat({ id }, (store) => store.delete(id));
      onDeleted(id);
    } catch (error) {
      toast.error(toRequestError(error).message);
    }
  }

  if (chats.length === 0) {
    return (
      <div className="p-4">
        <EmptyState title="No chats yet" icon={<ChatOutlined />}>
          Your conversations with the tutor appear here.
        </EmptyState>
      </div>
    );
  }

  return (
    <>
      <ul className="flex flex-col p-2">
        {chats.map((chat) => (
          <li
            key={chat.id}
            className={`flex items-center rounded-control ${
              chat.id === openChatId ? "bg-nav-active-bg" : ""
            }`}
          >
            <button
              type="button"
              aria-current={chat.id === openChatId ? "true" : undefined}
              onClick={() =>
                onOpen({ id: chat.id, courseId: chat.courseId ?? null })
              }
              className="min-h-14 min-w-0 grow rounded-control px-2.5 py-1.5 text-left hover:bg-surface-hover"
            >
              <span className="line-clamp-2 font-medium wrap-anywhere">
                {chat.title ?? "Untitled chat"}
              </span>
              <span className="block truncate text-[13px]/[18px] text-fg-muted">
                {formatDateTime(chat.updatedAt)}
                {chat.courseId &&
                  courseTitles.has(chat.courseId) &&
                  `, ${courseTitles.get(chat.courseId)}`}
              </span>
            </button>
            <ChatMenu
              title={chat.title ?? "Untitled chat"}
              onRename={() => setRenamed(chat)}
              onDelete={() => handleDelete(chat)}
            />
          </li>
        ))}
      </ul>
      {tutorChats.length === first && first < MOST && (
        <div className="px-4 pb-4">
          <Button onClick={() => setFirst(MOST)}>Show older chats</Button>
        </div>
      )}
      {renamed && (
        <RenameDialog chat={renamed} onClose={() => setRenamed(null)} />
      )}
    </>
  );
}

function ChatMenu({
  title,
  onRename,
  onDelete,
}: {
  title: string;
  onRename: () => void;
  onDelete: () => void;
}) {
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const choose = (action: () => void) => () => {
    setAnchor(null);
    action();
  };

  return (
    <>
      <IconButton
        aria-label={`Actions for ${title}`}
        aria-haspopup="menu"
        onClick={(event) => setAnchor(event.currentTarget)}
      >
        <MoreVert />
      </IconButton>
      <Menu
        anchorEl={anchor}
        open={anchor !== null}
        onClose={() => setAnchor(null)}
      >
        <MenuItem onClick={choose(onRename)}>Rename</MenuItem>
        <MenuItem onClick={choose(onDelete)} sx={{ color: "error.main" }}>
          Delete
        </MenuItem>
      </Menu>
    </>
  );
}

function RenameDialog({ chat, onClose }: { chat: Chat; onClose: () => void }) {
  const [title, setTitle] = useState(chat.title ?? "");
  const [error, setError] = useState<string | null>(null);
  const [rename, isRunning] = useRequest<TutorChatListRenameMutation>(graphql`
    mutation TutorChatListRenameMutation($id: UUID!, $title: String!) {
      renameTutorChat(id: $id, title: $title) {
        id
        title
      }
    }
  `);

  async function save() {
    try {
      await rename({ id: chat.id, title: title.trim() });
      onClose();
    } catch (caught) {
      setError(toRequestError(caught).message);
    }
  }

  return (
    <AppDialog
      open
      compact
      title="Rename chat"
      onClose={onClose}
      actions={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button
            variant="contained"
            disabled={!title.trim() || isRunning}
            onClick={save}
          >
            Save
          </Button>
        </>
      }
    >
      <form
        onSubmit={(event) => {
          event.preventDefault();
          if (title.trim()) void save();
        }}
        className="flex flex-col gap-3 pt-1"
      >
        {error && <Alert severity="error">{error}</Alert>}
        <TextField
          label="Title"
          value={title}
          onChange={(event) => setTitle(event.target.value)}
          autoFocus
          fullWidth
          slotProps={{ htmlInput: { maxLength: 200 } }}
        />
      </form>
    </AppDialog>
  );
}
