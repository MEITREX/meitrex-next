import type { ForumApiContentNameQuery } from "@/__generated__/ForumApiContentNameQuery.graphql";
import type { ForumApiDeletePostMutation } from "@/__generated__/ForumApiDeletePostMutation.graphql";
import type { ForumApiDeleteThreadMutation } from "@/__generated__/ForumApiDeleteThreadMutation.graphql";
import type { ForumApiSelectAnswerMutation } from "@/__generated__/ForumApiSelectAnswerMutation.graphql";
import type { ForumApiThreadDetailQuery } from "@/__generated__/ForumApiThreadDetailQuery.graphql";
import { toRequestError, useRequest } from "@/src/request";
import { EmptyState } from "@/components/ui/EmptyState";
import { useConfirmation } from "@/src/useConfirmation";
import { ChevronLeft, PermMediaOutlined, Reply } from "@mui/icons-material";
import { Button } from "@mui/material";
import { Link, useParams, useReopened, useRouter } from "@/src/navigation";
import { Suspense, useEffect, useRef, useState } from "react";
import toast from "react-hot-toast";
import { fetchQuery, useLazyLoadQuery, useRelayEnvironment } from "react-relay";
import {
  forumApiContentNameQuery,
  forumApiDeletePostMutation,
  forumApiDeleteThreadMutation,
  forumApiSelectAnswerMutation,
  forumApiThreadDetailQuery,
  type Post,
  type ThreadWithPosts,
} from "../api/ForumApi";
import { type AuthorRef, AuthorsProvider } from "../authors/AuthorsProvider";
import { PostCard } from "../post/PostCard";
import { ReplyForm } from "../post/ReplyForm";
import { useForumPlace, useForumUser } from "../useForum";
import { ThreadChips } from "./ThreadChips";

export default function ThreadDetail() {
  const { threadId } = useParams<{ threadId: string }>();
  const { href } = useForumPlace();
  const environment = useRelayEnvironment();
  const { thread } = useLazyLoadQuery<ForumApiThreadDetailQuery>(
    forumApiThreadDetailQuery,
    { id: threadId },
    { fetchPolicy: "network-only" },
  );
  useReopened(() => {
    fetchQuery<ForumApiThreadDetailQuery>(
      environment,
      forumApiThreadDetailQuery,
      { id: threadId },
    ).subscribe({});
  });

  return (
    <div className="flex max-w-4xl flex-col gap-4">
      <Button
        component={Link}
        href={href}
        startIcon={<ChevronLeft />}
        sx={{ alignSelf: "start", ml: -1 }}
      >
        All threads
      </Button>
      {thread ? (
        <Thread key={threadId} thread={thread} />
      ) : (
        <EmptyState title="Thread not found">
          It may have been deleted.
        </EmptyState>
      )}
    </div>
  );
}

function Thread({ thread }: { thread: ThreadWithPosts }) {
  const { courseId, contentId, href } = useForumPlace();
  const user = useForumUser(courseId);
  const router = useRouter();
  const confirm = useConfirmation();

  const [isReplying, setReplying] = useState(false);
  const [replyToId, setReplyToId] = useState<string | null>(null);

  const [deleteThread] = useRequest<ForumApiDeleteThreadMutation>(
    forumApiDeleteThreadMutation,
  );
  const [deletePost] = useRequest<ForumApiDeletePostMutation>(
    forumApiDeletePostMutation,
  );
  const [selectAnswer] = useRequest<ForumApiSelectAnswerMutation>(
    forumApiSelectAnswerMutation,
  );

  // A deleted post leaves a gap in the stored list.
  const posts = thread.posts.filter(Boolean);
  const opening = thread.question ?? thread.info;
  const acceptedId = thread.selectedAnswer?.id;
  const reference = thread.threadContentReference;
  const canAccept =
    thread.__typename === "QuestionThread" &&
    (thread.creatorId === user.id || user.isModerator);

  const authors: AuthorRef[] = [
    { id: thread.creatorId, anonymous: thread.anonymous },
    ...posts.flatMap((post) =>
      [post, post.reference].flatMap((each) =>
        each ? [{ id: each.authorId, anonymous: each.anonymous }] : [],
      ),
    ),
  ];

  async function attempt(action: () => Promise<unknown>) {
    try {
      await action();
    } catch (error) {
      toast.error(toRequestError(error).message);
    }
  }

  async function handleDeleteThread() {
    const isSure = await confirm({
      title: "Delete thread",
      confirmText: "Delete",
      severity: "error",
      message: `Delete “${thread.title}” with all answers? This can't be undone.`,
    });
    if (!isSure) return;
    await attempt(async () => {
      await deleteThread({ threadId: thread.id });
      router.replace(href);
    });
  }

  async function handleDeletePost(post: Post) {
    const isSure = await confirm({
      title: "Delete answer",
      confirmText: "Delete",
      severity: "error",
      message: "Delete this answer? This can't be undone.",
    });
    if (!isSure) return;
    await attempt(() =>
      deletePost({ postId: post.id }, (store) => {
        const record = store.get(thread.id);
        const rest = (record?.getLinkedRecords("posts") ?? []).filter(
          (other) => other && other.getDataID() !== post.id,
        );
        record?.setLinkedRecords(rest, "posts");
        record?.setValue(rest.length, "numberOfPosts");
        store.delete(post.id);
      }),
    );
    if (post.id === replyToId) setReplyToId(null);
  }

  function replyTo(id: string | null) {
    setReplyToId(id);
    setReplying(true);
  }

  return (
    <AuthorsProvider authors={authors} isThread>
      {opening && (
        <PostCard
          post={opening}
          heading={
            <h2 className="mb-1 text-[22px]/7 font-medium wrap-anywhere">
              {thread.title}
            </h2>
          }
          footer={
            <div className="flex flex-wrap items-center gap-x-3">
              <ThreadChips thread={thread} />
              {reference && reference.contentId !== contentId && (
                <Suspense fallback={null}>
                  <ContentReference
                    contentId={reference.contentId}
                    href={`/courses/${courseId}/media/${reference.contentId}/forum/${thread.id}`}
                  />
                </Suspense>
              )}
            </div>
          }
          onDelete={handleDeleteThread}
        />
      )}

      <h3 className="text-[19px]/6 font-medium">
        {posts.length === 0
          ? "No answers yet"
          : posts.length === 1
            ? "1 answer"
            : `${posts.length} answers`}
      </h3>
      {posts.length > 0 && (
        <ul className="flex flex-col gap-3">
          {posts.map((post) => (
            <li key={post.id}>
              <PostCard
                post={post}
                reference={post.reference}
                isAccepted={post.id === acceptedId}
                onAccept={
                  canAccept
                    ? () => attempt(() => selectAnswer({ postId: post.id }))
                    : undefined
                }
                onReply={() => replyTo(post.id)}
                onDelete={() => handleDeletePost(post)}
              />
            </li>
          ))}
        </ul>
      )}

      {isReplying ? (
        <ScrollIntoView trigger={replyToId}>
          <ReplyForm
            threadId={thread.id}
            replyTo={posts.find(({ id }) => id === replyToId) ?? null}
            onClearReplyTo={() => setReplyToId(null)}
            onClose={() => {
              setReplying(false);
              setReplyToId(null);
            }}
          />
        </ScrollIntoView>
      ) : (
        <Button
          variant="contained"
          startIcon={<Reply />}
          onClick={() => replyTo(null)}
          sx={{ alignSelf: "start" }}
        >
          Answer
        </Button>
      )}
    </AuthorsProvider>
  );
}

/** The reply button may be far above the form that it opens. */
function ScrollIntoView({
  trigger,
  children,
}: {
  trigger: unknown;
  children: React.ReactNode;
}) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    ref.current?.scrollIntoView({ block: "nearest" });
  }, [trigger]);
  return <div ref={ref}>{children}</div>;
}

/** The content a thread is about. */
function ContentReference({
  contentId,
  href,
}: {
  contentId: string;
  href: string;
}) {
  const { findContentsByIds } = useLazyLoadQuery<ForumApiContentNameQuery>(
    forumApiContentNameQuery,
    { id: contentId },
  );
  const name = findContentsByIds.at(0)?.metadata.name;
  if (!name) return null;
  return (
    <Link
      href={href}
      className="flex min-h-8 min-w-0 items-center gap-1.5 text-sm text-primary hover:underline max-wide:min-h-tap"
    >
      <PermMediaOutlined aria-hidden fontSize="small" />
      <span className="min-w-0 wrap-anywhere">About “{name}”</span>
    </Link>
  );
}
