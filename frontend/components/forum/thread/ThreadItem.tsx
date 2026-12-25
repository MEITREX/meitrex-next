import { formatDateTime } from "@/components/media/format";
import { Card } from "@/components/ui/Card";
import { ChatBubbleOutlined } from "@mui/icons-material";
import { Link } from "@/src/navigation";
import type { ThreadSummary } from "../api/ForumApi";
import { Author } from "../authors/Author";
import { htmlToText } from "../richTextEditor/html";
import { Votes } from "../shared/Votes";
import { useForumPlace } from "../useForum";
import { ThreadChips } from "./ThreadChips";

export default function ThreadItem({ thread }: { thread: ThreadSummary }) {
  const { href } = useForumPlace();
  const post = thread.question ?? thread.info;
  const { numberOfPosts: count } = thread;

  return (
    <Card as="li" className="flex gap-2 pl-2! sm:gap-3 sm:pl-3!">
      {post && <Votes post={post} />}
      <div className="flex min-w-0 grow flex-col gap-1">
        <h3 className="text-base font-medium">
          <Link
            href={`${href}/${thread.id}`}
            className="block py-1 wrap-anywhere text-primary hover:underline max-wide:py-2.5"
          >
            {thread.title}
          </Link>
        </h3>
        {post && (
          <p className="line-clamp-2 text-sm wrap-anywhere text-fg-muted">
            {htmlToText(post.content)}
          </p>
        )}
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[13px] text-fg-muted">
          <Author
            author={{ id: thread.creatorId, anonymous: thread.anonymous }}
            hasPicture
          />
          {thread.creationTime && (
            <span>{formatDateTime(thread.creationTime)}</span>
          )}
          <span className="flex items-center gap-1">
            <ChatBubbleOutlined aria-hidden sx={{ fontSize: 16 }} />
            {count} {count === 1 ? "answer" : "answers"}
          </span>
          <ThreadChips thread={thread} />
        </div>
      </div>
    </Card>
  );
}
