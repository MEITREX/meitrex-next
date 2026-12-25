import type { CourseLeaderboardQuery } from "@/__generated__/CourseLeaderboardQuery.graphql";
import {
  type LeaderboardPeriod,
  useFeatures,
} from "@/components/gamification-guard/useFeatures";
import { EmptyState } from "@/components/ui/EmptyState";
import { LoadingState } from "@/components/ui/LoadingState";
import {
  ChevronLeft,
  ChevronRight,
  EmojiEventsOutlined,
} from "@mui/icons-material";
import { Button, IconButton, Tab, Tabs } from "@mui/material";
import { Suspense, useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { LeaderboardRows } from "./LeaderboardRows";
import {
  periodLabels,
  periodRange,
  periods,
  periodStart,
  toDateString,
} from "./periods";
import { rankLeaderboard } from "./ranking";

const ROWS_AT_FIRST = 20;

/** The leaderboards of a course for the periods the course uses. */
export default function CourseLeaderboard({ courseId }: { courseId: string }) {
  const { leaderboardPeriods } = useFeatures(courseId);
  const offered = periods.filter((period) =>
    leaderboardPeriods.includes(period),
  );
  const [period, setPeriod] = useState(offered[0]);
  /** How many weeks or months to look into the past. */
  const [back, setBack] = useState(0);

  return (
    <div className="mx-auto max-w-3xl">
      {offered.length > 1 && (
        <Tabs
          value={period}
          onChange={(_, newPeriod: LeaderboardPeriod) => {
            setPeriod(newPeriod);
            setBack(0);
          }}
          aria-label="Period"
          variant="fullWidth"
        >
          {offered.map((value) => (
            <Tab key={value} value={value} label={periodLabels[value]} />
          ))}
        </Tabs>
      )}
      <div className="my-3 flex min-h-tap items-center justify-center gap-2">
        {period !== "ALL_TIME" && (
          <IconButton
            aria-label="Earlier period"
            onClick={() => setBack(back + 1)}
          >
            <ChevronLeft />
          </IconButton>
        )}
        <h2
          aria-live="polite"
          className="min-w-44 text-center text-base font-medium"
        >
          {periodRange(period, periodStart(period, back))}
        </h2>
        {period !== "ALL_TIME" && (
          <IconButton
            aria-label="Later period"
            disabled={back === 0}
            onClick={() => setBack(back - 1)}
          >
            <ChevronRight />
          </IconButton>
        )}
      </div>
      <Suspense fallback={<LoadingState />}>
        <Ranking
          key={`${period} ${back}`}
          courseId={courseId}
          period={period}
          back={back}
        />
      </Suspense>
    </div>
  );
}

function Ranking({
  courseId,
  period,
  back,
}: {
  courseId: string;
  period: LeaderboardPeriod;
  back: number;
}) {
  const [showsAll, setShowsAll] = useState(false);
  const date = toDateString(periodStart(period, back));
  const data = useLazyLoadQuery<CourseLeaderboardQuery>(
    graphql`
      query CourseLeaderboardQuery(
        $courseId: ID!
        $date: String!
        $isWeekly: Boolean!
        $isMonthly: Boolean!
        $isAllTime: Boolean!
      ) {
        currentUserInfo {
          id
        }
        weekly: getWeeklyCourseLeaderboards(courseID: $courseId, date: $date)
          @include(if: $isWeekly) {
          id
          startDate
          userScores {
            id
            score
            user {
              id
              refUserID
              name
            }
          }
        }
        monthly: getMonthlyCourseLeaderboards(courseID: $courseId, date: $date)
          @include(if: $isMonthly) {
          id
          startDate
          userScores {
            id
            score
            user {
              id
              refUserID
              name
            }
          }
        }
        allTime: getAllTimeCourseLeaderboards(courseID: $courseId, date: $date)
          @include(if: $isAllTime) {
          id
          startDate
          userScores {
            id
            score
            user {
              id
              refUserID
              name
            }
          }
        }
      }
    `,
    {
      courseId,
      date,
      isWeekly: period === "WEEKLY",
      isMonthly: period === "MONTHLY",
      isAllTime: period === "ALL_TIME",
    },
    { fetchPolicy: "store-and-network" },
  );

  // The server returns all leaderboards since the date, but only if somebody
  // has scored; for all-time it is a single one.
  const leaderboard =
    period === "ALL_TIME"
      ? data.allTime?.[0]
      : (data.weekly ?? data.monthly)?.find(
          ({ startDate }) => startDate === date,
        );
  const ranking = rankLeaderboard(leaderboard?.userScores);
  const userId = data.currentUserInfo.id;

  if (ranking.length === 0) {
    return (
      <EmptyState title="Nobody is here yet" icon={<EmojiEventsOutlined />}>
        {back === 0
          ? "Finish a quiz, an exercise sheet or a set of flashcards to be the first."
          : "Nobody has collected points in this period."}
      </EmptyState>
    );
  }

  const shown = showsAll
    ? ranking
    : ranking.filter(
        (entry, index) => index < ROWS_AT_FIRST || entry.userId === userId,
      );
  return (
    <>
      <LeaderboardRows ranking={shown} highlightUserId={userId} />
      {shown.length < ranking.length && (
        <div className="mt-4 text-center">
          <Button variant="outlined" onClick={() => setShowsAll(true)}>
            Show all {ranking.length}
          </Button>
        </div>
      )}
    </>
  );
}
