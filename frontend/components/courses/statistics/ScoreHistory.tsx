import type { RewardChangeReason } from "@/__generated__/ScoreStatisticsQuery.graphql";
import { ContentLink } from "@/components/content-link/ContentLink";
import { formatDayAndTime } from "@/components/courses/shared/dates";
import { ContentGrid } from "@/components/courses/shared/StageItem";
import { Button } from "@mui/material";
import { orderBy } from "lodash-es";
import { useState } from "react";
import type { Scores } from "./ScoreChart";
import { type ScoreName, scoreKinds } from "./scores";

const PAGE_SIZE = 20;

const reasons: Record<RewardChangeReason, string> = {
  CONTENT_DONE: "Content done",
  CONTENT_REVIEWED: "Content repeated",
  CONTENT_DUE_FOR_LEARNING: "Planned content not done",
  CONTENT_DUE_FOR_REPETITION: "Content due for repetition",
  COMPOSITE_VALUE: "Other scores changed",
  "%future added value": "Other reason",
};

type Entry = Scores[ScoreName]["log"][number] & { name: ScoreName };

export function ScoreHistory({
  courseId,
  scores,
  selected,
}: {
  courseId: string;
  scores: Scores;
  selected: ScoreName[];
}) {
  const [limit, setLimit] = useState(PAGE_SIZE);
  const entries = orderBy(
    selected.flatMap((name) =>
      scores[name].log.map((entry): Entry => ({ ...entry, name })),
    ),
    ({ date }) => new Date(date).getTime(),
    "desc",
  );

  if (entries.length === 0) {
    return (
      <p className="text-fg-muted">
        {selected.length === 0
          ? "Choose at least one score above."
          : "These scores have not changed yet."}
      </p>
    );
  }
  return (
    <>
      <ul className="divide-y divide-line-strong rounded-card border border-line-strong">
        {entries.slice(0, limit).map((entry, index) => (
          <HistoryEntry
            key={`${entry.name}-${entry.date}-${index}`}
            courseId={courseId}
            entry={entry}
          />
        ))}
      </ul>
      {entries.length > limit && (
        <Button onClick={() => setLimit(limit + PAGE_SIZE)} sx={{ mt: 1 }}>
          Show more
        </Button>
      )}
    </>
  );
}

function HistoryEntry({
  courseId,
  entry: { name, date, difference, reason, associatedContents },
}: {
  courseId: string;
  entry: Entry;
}) {
  const [isOpen, setIsOpen] = useState(false);
  const { label, colour, icon: Icon } = scoreKinds[name];
  // Contents that were deleted later are missing.
  const contents = associatedContents.filter((content) => content != null);

  return (
    <li className="flex flex-col gap-2.5 px-3 py-3 sm:px-5">
      <div className="flex items-center gap-3">
        <Icon sx={{ color: colour }} />
        <div className="min-w-0 grow">
          <p className="font-medium">
            {label}{" "}
            <span className={difference < 0 ? "text-error" : "text-success"}>
              {difference > 0 ? `+${difference}` : difference}
            </span>
          </p>
          <p className="text-sm/5 text-fg-muted">
            {formatDayAndTime(date)}, {reasons[reason]?.toLowerCase()}
          </p>
        </div>
        {contents.length > 0 && (
          <Button
            aria-expanded={isOpen}
            aria-label={`${isOpen ? "Hide" : "Show"} contents`}
            onClick={() => setIsOpen(!isOpen)}
            sx={{ mr: -1.5 }}
          >
            {isOpen ? "Hide" : "Show"}
          </Button>
        )}
      </div>
      {isOpen && (
        <ContentGrid>
          {contents.map((content) => (
            <ContentLink
              key={content.id}
              courseId={courseId}
              _content={content}
              size="small"
            />
          ))}
        </ContentGrid>
      )}
    </li>
  );
}
