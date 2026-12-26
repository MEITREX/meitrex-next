import type { ForumApiUpdatePostMutation } from "@/__generated__/ForumApiUpdatePostMutation.graphql";
import { formatDateTime } from "@/components/media/format";
import { toRequestError, useRequest } from "@/src/request";
import {
  CheckCircle,
  CheckCircleOutlined,
  DeleteOutlined,
  EditOutlined,
  MoreVert,
  Reply,
  SubdirectoryArrowRight,
} from "@mui/icons-material";
import {
  Alert,
  Button,
  IconButton,
  ListItemIcon,
  ListItemText,
  Menu,
  MenuItem,
} from "@mui/material";
import { useHash } from "@/src/navigation";
import { type ReactNode, useState } from "react";
import { forumApiUpdatePostMutation, type Post } from "../api/ForumApi";
import { Author, useAuthorName } from "../authors/Author";
import ContentViewer from "../richTextEditor/ContentViewer";
import { htmlToText, isBlank } from "../richTextEditor/html";
import TextEditor from "../richTextEditor/TextEditor";
import { Votes } from "../shared/Votes";
import { useForumPlace, useForumUser } from "../useForum";

/** One post: the opening post of a thread, or an answer. */
export function PostCard({
  post,
  heading,
  reference,
  footer,
  isAccepted = false,
  onAccept,
  onReply,
  onDelete,
}: {
  post: Omit<Post, "reference">;
  /** The title of the thread, for its opening post. */
  heading?: ReactNode;
  /** The post that this one answers. */
  reference?: Post["reference"];
  footer?: ReactNode;
  isAccepted?: boolean;
  /** Missing if the user may not choose the answer. */
  onAccept?: () => void;
  onReply?: () => void;
  onDelete: () => void;
}) {
  const { courseId } = useForumPlace();
  const user = useForumUser(courseId);
  const [isEditing, setEditing] = useState(false);
  const isAuthor = post.authorId === user.id;
  // where links of notifications lead
  const anchor = `post-${post.id}`;
  const isLinked = useHash() === `#${anchor}`;

  return (
    <article
      id={anchor}
      className={`flex min-w-0 scroll-mt-4 gap-2 rounded-card border py-3 pr-2 pl-2 sm:gap-3 sm:py-4 sm:pl-3 ${
        isLinked ? "outline-2 outline-primary" : ""
      } ${
        isAccepted
          ? "border-success bg-success-soft"
          : heading
            ? "border-transparent bg-surface-muted"
            : "border-line-strong"
      }`}
    >
      <Votes post={post} />
      <div className="flex min-w-0 grow flex-col gap-2">
        <div className="flex items-start gap-1">
          <div className="min-w-0 grow">
            {heading}
            <div className="flex flex-wrap items-center gap-x-3 text-[13px] text-fg-muted">
              <Author
                author={{ id: post.authorId, anonymous: post.anonymous }}
                hasPicture
              />
              <span>
                {formatDateTime(post.creationTime)}
                {post.edited && ", edited"}
              </span>
              {isAccepted && (
                <span className="flex items-center gap-1 font-medium text-success">
                  <CheckCircle aria-hidden sx={{ fontSize: 18 }} />
                  Accepted answer
                </span>
              )}
            </div>
          </div>
          {(isAuthor || user.isModerator) && !isEditing && (
            <PostMenu
              onEdit={isAuthor ? () => setEditing(true) : undefined}
              onDelete={onDelete}
            />
          )}
        </div>
        {reference && <Quote reference={reference} />}
        {isEditing ? (
          <EditForm post={post} onClose={() => setEditing(false)} />
        ) : (
          <div className="pr-2">
            <ContentViewer htmlContent={post.content} />
          </div>
        )}
        {!isEditing && (onReply || onAccept) && (
          <div className="-ml-1.5 flex flex-wrap gap-1">
            {onReply && (
              <Button size="small" startIcon={<Reply />} onClick={onReply}>
                Reply
              </Button>
            )}
            {onAccept && (
              <Button
                size="small"
                color={isAccepted ? "inherit" : "success"}
                startIcon={<CheckCircleOutlined />}
                onClick={onAccept}
              >
                {isAccepted ? "Not the answer" : "Accept as answer"}
              </Button>
            )}
          </div>
        )}
        {footer}
      </div>
    </article>
  );
}

function PostMenu({
  onEdit,
  onDelete,
}: {
  onEdit?: () => void;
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
        aria-label="Actions"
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
        {onEdit && (
          <MenuItem onClick={choose(onEdit)}>
            <ListItemIcon>
              <EditOutlined fontSize="small" />
            </ListItemIcon>
            <ListItemText>Edit</ListItemText>
          </MenuItem>
        )}
        <MenuItem onClick={choose(onDelete)} sx={{ color: "error.main" }}>
          <ListItemIcon>
            <DeleteOutlined fontSize="small" color="error" />
          </ListItemIcon>
          <ListItemText>Delete</ListItemText>
        </MenuItem>
      </Menu>
    </>
  );
}

/** The first line of the post that is answered. */
export function Quote({
  reference,
}: {
  reference: NonNullable<Post["reference"]>;
}) {
  const name = useAuthorName({
    id: reference.authorId,
    anonymous: reference.anonymous,
  });
  return (
    <div className="mr-2 flex items-center gap-1.5 rounded-control bg-primary-soft px-2 py-1.5 text-sm">
      <SubdirectoryArrowRight fontSize="small" className="flex-none" />
      <span className="min-w-0 truncate">
        <span className="font-medium">{name}:</span>{" "}
        {htmlToText(reference.content)}
      </span>
    </div>
  );
}

function EditForm({
  post,
  onClose,
}: {
  post: Omit<Post, "reference">;
  onClose: () => void;
}) {
  const [content, setContent] = useState(post.content);
  const [error, setError] = useState<string | null>(null);
  const [update, isSaving] = useRequest<ForumApiUpdatePostMutation>(
    forumApiUpdatePostMutation,
  );

  async function save() {
    try {
      await update({ post: { id: post.id, content } });
      onClose();
    } catch (caught) {
      setError(toRequestError(caught).message);
    }
  }

  return (
    <div className="flex flex-col gap-3 pr-2">
      <TextEditor
        label="Text"
        initialContent={post.content}
        onContentChange={setContent}
        autoFocus
      />
      {error && <Alert severity="error">{error}</Alert>}
      <div className="flex flex-wrap gap-2">
        <Button
          variant="contained"
          disabled={isBlank(content) || isSaving}
          onClick={save}
        >
          Save
        </Button>
        <Button onClick={onClose}>Cancel</Button>
      </div>
    </div>
  );
}
