import type { ForumApiCourseNameQuery } from "@/__generated__/ForumApiCourseNameQuery.graphql";
import { formatDateTime } from "@/components/media/format";
import { Card } from "@/components/ui/Card";
import { Link, useParams } from "@/src/navigation";
import { Suspense } from "react";
import { useLazyLoadQuery } from "react-relay";
import { forumApiCourseNameQuery } from "../api/ForumApi";
import { useAuthorName } from "../authors/Author";
import { type AuthorRef, AuthorsProvider } from "../authors/AuthorsProvider";
import { htmlToText } from "../richTextEditor/html";

type ForumActivityEntry = {
  readonly courseId?: string | null;
  readonly creationTime: string;
  readonly thread: {
    readonly id: string;
    readonly title: string;
    readonly creatorId: string;
    readonly anonymous: boolean;
  };
  readonly post?: {
    readonly id: string;
    readonly content: string;
    readonly authorId: string;
    readonly anonymous: boolean;
  } | null;
};

/** A new thread or answer, with a link to it. */
export default function ForumActivity({
  data,
  displayCourseName = false,
}: {
  data: ForumActivityEntry | null | undefined;
  displayCourseName?: boolean;
}) {
  const params = useParams<{ courseId?: string }>();
  if (!data) return null;

  const { creationTime, thread, post } = data;
  const courseId = data.courseId ?? params.courseId;
  const author = post
    ? { id: post.authorId, anonymous: post.anonymous }
    : { id: thread.creatorId, anonymous: thread.anonymous };
  const content = (
    <>
      <p className="text-[13px] wrap-anywhere text-fg-muted">
        {post ? "Answer" : "New thread"} by{" "}
        <AuthorsProvider authors={[author]}>
          <Name author={author} />
        </AuthorsProvider>
        , {formatDateTime(creationTime)}
        {displayCourseName && courseId && (
          <Suspense fallback={null}>
            <CourseName courseId={courseId} />
          </Suspense>
        )}
      </p>
      <p className="font-medium wrap-anywhere">{thread.title}</p>
      {post && (
        <p className="line-clamp-1 text-sm wrap-anywhere text-fg-muted">
          {htmlToText(post.content)}
        </p>
      )}
    </>
  );

  return courseId ? (
    <Card
      as={Link}
      href={`/courses/${courseId}/forum/${thread.id}`}
      className="mb-2 p-3! sm:px-4!"
    >
      {content}
    </Card>
  ) : (
    <Card className="mb-2 p-3! sm:px-4!">{content}</Card>
  );
}

function Name({ author }: { author: AuthorRef }) {
  return useAuthorName(author);
}

function CourseName({ courseId }: { courseId: string }) {
  const { coursesByIds } = useLazyLoadQuery<ForumApiCourseNameQuery>(
    forumApiCourseNameQuery,
    { id: courseId },
  );
  const title = coursesByIds.at(0)?.title;
  return title ? ` in ${title}` : null;
}
