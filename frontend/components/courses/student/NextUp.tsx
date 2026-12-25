import type { NextUpFragment$key } from "@/__generated__/NextUpFragment.graphql";
import { ContentIcon } from "@/components/content-link/ContentIcon";
import { useContentInfo } from "@/components/content-link/ContentLink";
import {
  chapterStatus,
  numberedTitle,
} from "@/components/courses/shared/chapters";
import {
  formatDay,
  formatDayAndTime,
  isPast,
  suggestedText,
} from "@/components/courses/shared/dates";
import { Card } from "@/components/ui/Card";
import { TaskAltRounded } from "@mui/icons-material";
import { Button } from "@mui/material";
import { Link } from "@/src/navigation";
import { lowerFirst } from "lodash-es";
import { graphql, useFragment } from "react-relay";
import type { StudentChapters } from "./useStudentChapters";

/** The one content the student should work on now. */
export function NextUp({
  courseId,
  data: { chapters, suggestions },
}: {
  courseId: string;
  data: StudentChapters;
}) {
  if (suggestions.length > 0) {
    return (
      <NextContent
        courseId={courseId}
        chapters={chapters}
        _suggestion={suggestions[0]}
      />
    );
  }
  if (chapters.length === 0) return null;

  const locked = chapters.find(
    (chapter) => chapterStatus(chapter) === "locked",
  );
  return (
    <Card as="section" muted aria-label="Next up">
      <div className="flex items-center gap-3.5">
        <TaskAltRounded className="flex-none text-success" />
        <div className="min-w-0">
          <p className="font-medium">Nothing to do right now</p>
          <p className="text-sm text-fg-muted wrap-anywhere">
            {locked
              ? `“${locked.title}” opens on ${formatDay(locked.startDate)}.`
              : "You have worked on everything that is open."}
          </p>
        </div>
      </div>
    </Card>
  );
}

function NextContent({
  courseId,
  chapters,
  _suggestion,
}: {
  courseId: string;
  chapters: StudentChapters["chapters"];
  _suggestion: NextUpFragment$key;
}) {
  const suggestion = useFragment(
    graphql`
      fragment NextUpFragment on Suggestion {
        type
        content {
          metadata {
            chapterId
          }
          ...ContentLinkFragment
        }
      }
    `,
    _suggestion,
  );
  const { content, kind, href, details, dueDate } = useContentInfo(
    suggestion.content,
    courseId,
  );
  const isRepetition = suggestion.type === "REPETITION";
  const { suggestedDate } = content.metadata;
  const index = chapters.findIndex(
    ({ id }) => id === suggestion.content.metadata.chapterId,
  );

  return (
    <Card
      as="section"
      muted
      aria-label="Next up"
      className="flex! flex-wrap items-center gap-3.5"
    >
      <ContentIcon kind={kind} />
      <div className="flex min-w-0 grow basis-50 flex-col gap-0.5">
        <span className="text-[13px]/[18px] text-fg-muted wrap-anywhere">
          {index < 0
            ? "Next up"
            : `Next up in ${numberedTitle(index, chapters[index].title)}`}
        </span>
        <span className="text-[17px]/6 font-medium wrap-anywhere">
          {content.metadata.name}
        </span>
        <span className="text-sm/5 text-fg-muted">
          {[
            kind.label,
            details,
            isRepetition
              ? "time to repeat"
              : dueDate
                ? `${isPast(dueDate) ? "was due" : "due"} ${formatDayAndTime(dueDate)}`
                : lowerFirst(suggestedText(suggestedDate)),
          ]
            .filter(Boolean)
            .join(", ")}
        </span>
      </div>
      <Button
        component={Link}
        href={href}
        variant="contained"
        className="max-sm:w-full"
      >
        {isRepetition ? "Repeat" : kind.action}
      </Button>
    </Card>
  );
}
