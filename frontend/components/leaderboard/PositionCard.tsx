import type { LeaderboardPeriod } from "@/components/gamification-guard/useFeatures";
import { Card } from "@/components/ui/Card";
import { LinearProgress, ToggleButton, ToggleButtonGroup } from "@mui/material";
import { Link } from "@/src/navigation";
import { useState } from "react";
import { LeaderboardRows } from "./LeaderboardRows";
import { periodLabels, periodRange, periods, periodStart } from "./periods";
import { excerpt, type RankedUser } from "./ranking";
import type { CourseRankings } from "./useCourseLeaderboards";

/** Position of a user in one course, compared with the best or the viewer. */
export function PositionCard({
  course,
  rankings,
  userId,
  viewerId,
}: {
  course: { id: string; title: string };
  rankings: CourseRankings;
  userId: string;
  viewerId: string;
}) {
  const offered = periods.filter((period) => rankings[period]);
  const [period, setPeriod] = useState(offered[0]);
  const ranking = rankings[period] ?? [];
  const position = ranking.find((entry) => entry.userId === userId);

  return (
    <Card as="section">
      <h3 className="text-base font-medium wrap-anywhere">
        <Link
          href={`/courses/${course.id}/leaderboard`}
          className="hover:underline"
        >
          {course.title}
        </Link>
      </h3>
      <p className="text-sm text-fg-muted">
        {periodRange(period, periodStart(period))}
      </p>
      {offered.length > 1 && (
        <ToggleButtonGroup
          exclusive
          fullWidth
          size="small"
          className="max-wide:[&>button]:min-h-tap"
          value={period}
          aria-label="Period"
          onChange={(_, value: LeaderboardPeriod | null) => {
            if (value) setPeriod(value);
          }}
          sx={{ my: 1.5 }}
        >
          {offered.map((value) => (
            <ToggleButton key={value} value={value}>
              {periodLabels[value]}
            </ToggleButton>
          ))}
        </ToggleButtonGroup>
      )}
      <p className="my-2">
        {position ? (
          <>
            Rank <strong className="font-medium">{position.rank}</strong> of{" "}
            {ranking.length}
          </>
        ) : (
          "Not on this leaderboard yet"
        )}
      </p>
      <Comparison ranking={ranking} userId={userId} viewerId={viewerId} />
      <LeaderboardRows
        ranking={excerpt(ranking, userId)}
        highlightUserId={userId}
        currentUserId={viewerId}
      />
    </Card>
  );
}

/** Own score next to the best one or, on other profiles, next to theirs. */
function Comparison({
  ranking,
  userId,
  viewerId,
}: {
  ranking: RankedUser[];
  userId: string;
  viewerId: string;
}) {
  const mine = ranking.find((entry) => entry.userId === viewerId)?.score ?? 0;
  const other =
    userId === viewerId
      ? ranking[0]
      : ranking.find((entry) => entry.userId === userId);
  if (!other) return null;

  const label = `Your score ${mine.toLocaleString("en")}, ${
    userId === viewerId ? "best score" : other.name
  } ${other.score.toLocaleString("en")}`;
  return (
    <div className="mb-3">
      <LinearProgress
        variant="determinate"
        aria-label={label}
        value={
          other.score > 0
            ? Math.max(0, Math.min(100, (mine / other.score) * 100))
            : 100
        }
      />
      <p className="mt-1 text-[13px]/[18px] text-fg-muted wrap-anywhere">
        {label}
      </p>
    </div>
  );
}
