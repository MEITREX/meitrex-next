import type { ForumApiAddPostMutation } from "@/__generated__/ForumApiAddPostMutation.graphql";
import { toRequestError, useRequest } from "@/src/request";
import { Close } from "@mui/icons-material";
import { Alert, Button, IconButton } from "@mui/material";
import { useState } from "react";
import { forumApiAddPostMutation, type Post } from "../api/ForumApi";
import { isBlank } from "../richTextEditor/html";
import TextEditor from "../richTextEditor/TextEditor";
import { AnonymousChoice } from "../shared/AnonymousChoice";
import { Quote } from "./PostCard";

/** The field for a new answer, to the thread or to one of its posts. */
export function ReplyForm({
  threadId,
  replyTo,
  onClearReplyTo,
  onClose,
}: {
  threadId: string;
  replyTo: Post | null;
  onClearReplyTo: () => void;
  onClose: () => void;
}) {
  const [content, setContent] = useState("");
  const [isAnonymous, setAnonymous] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [addPost, isSending] = useRequest<ForumApiAddPostMutation>(
    forumApiAddPostMutation,
  );

  async function send() {
    setError(null);
    try {
      await addPost(
        {
          post: {
            content,
            threadId,
            reference: replyTo?.id,
            anonymous: isAnonymous,
          },
        },
        (store) => {
          const thread = store.get(threadId);
          const post = store.getRootField("addPost");
          if (!thread || !post) return;
          const posts = thread.getLinkedRecords("posts") ?? [];
          thread.setLinkedRecords([...posts, post], "posts");
          thread.setValue(posts.length + 1, "numberOfPosts");
        },
      );
      onClose();
    } catch (caught) {
      setError(toRequestError(caught).message);
    }
  }

  return (
    <section aria-label="Your answer" className="flex flex-col gap-3">
      {replyTo && (
        <div className="flex items-center gap-1">
          <div className="min-w-0 grow">
            <Quote reference={replyTo} />
          </div>
          <IconButton
            aria-label="Answer the thread instead"
            onClick={onClearReplyTo}
          >
            <Close />
          </IconButton>
        </div>
      )}
      <TextEditor label="Your answer" onContentChange={setContent} autoFocus />
      <AnonymousChoice checked={isAnonymous} onChange={setAnonymous} />
      {error && <Alert severity="error">{error}</Alert>}
      <div className="flex flex-wrap gap-2">
        <Button
          variant="contained"
          disabled={isBlank(content) || isSending}
          onClick={send}
        >
          Post answer
        </Button>
        <Button onClick={onClose}>Cancel</Button>
      </div>
    </section>
  );
}
