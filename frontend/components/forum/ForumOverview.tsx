import type { ForumApiThreadsQuery } from "@/__generated__/ForumApiThreadsQuery.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { Add, ForumOutlined } from "@mui/icons-material";
import {
  Button,
  MenuItem,
  TextField,
  ToggleButton,
  ToggleButtonGroup,
} from "@mui/material";
import { Link } from "@/src/navigation";
import { useState } from "react";
import { useLazyLoadQuery } from "react-relay";
import { forumApiThreadsQuery, type ThreadSummary } from "./api/ForumApi";
import ThreadList from "./thread/ThreadList";
import { useForumPlace } from "./useForum";

type Kind = "all" | ThreadSummary["__typename"];

const kinds: { value: Kind; label: string }[] = [
  { value: "all", label: "All" },
  { value: "QuestionThread", label: "Questions" },
  { value: "InfoThread", label: "Information" },
];

/** All threads of the course, or those about one content. */
export default function ForumOverview() {
  const { courseId, contentId, href } = useForumPlace();
  const data = useLazyLoadQuery<ForumApiThreadsQuery>(
    forumApiThreadsQuery,
    {
      courseId,
      hasContentId: contentId !== undefined,
      // Not used without a content, but it has to be an id.
      contentId: contentId ?? courseId,
    },
    { fetchPolicy: "network-only" },
  );
  const threads =
    data.forumByCourseId?.threads ?? data.threadsByContentId ?? [];

  const [kind, setKind] = useState<Kind>("all");
  const [isOldestFirst, setOldestFirst] = useState(false);

  const time = ({ creationTime }: ThreadSummary) =>
    new Date(creationTime ?? 0).getTime();
  const shown = threads
    .filter(({ __typename }) => kind === "all" || __typename === kind)
    .toSorted((a, b) => (time(b) - time(a)) * (isOldestFirst ? -1 : 1));

  const newThread = (
    <Button
      component={Link}
      href={`${href}/create`}
      variant="contained"
      startIcon={<Add />}
    >
      New thread
    </Button>
  );

  if (threads.length === 0) {
    return (
      <EmptyState
        title={
          contentId
            ? "Nobody has written about this content yet"
            : "Nobody has written anything yet"
        }
        icon={<ForumOutlined />}
        action={newThread}
      >
        Ask a question, or share something with the others in this course.
      </EmptyState>
    );
  }

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center gap-3">
        <ToggleButtonGroup
          exclusive
          size="small"
          aria-label="Kind of thread"
          value={kind}
          onChange={(_, next: Kind | null) => next && setKind(next)}
        >
          {kinds.map(({ value, label }) => (
            <ToggleButton
              key={value}
              value={value}
              sx={{ textTransform: "none", px: 1.5 }}
            >
              {label}
            </ToggleButton>
          ))}
        </ToggleButtonGroup>
        <TextField
          select
          size="small"
          label="Order"
          value={isOldestFirst ? "oldest" : "newest"}
          onChange={(event) => setOldestFirst(event.target.value === "oldest")}
          sx={{ minWidth: 150 }}
        >
          <MenuItem value="newest">Newest first</MenuItem>
          <MenuItem value="oldest">Oldest first</MenuItem>
        </TextField>
        <div className="wide:ml-auto">{newThread}</div>
      </div>
      {contentId && (
        <p className="text-sm text-fg-muted">
          Only threads about this content.{" "}
          <Link
            href={`/courses/${courseId}/forum`}
            className="text-primary hover:underline"
          >
            Whole forum
          </Link>
        </p>
      )}
      {shown.length > 0 ? (
        <ThreadList threads={shown} />
      ) : (
        <EmptyState title="Nothing of this kind yet" />
      )}
    </div>
  );
}
