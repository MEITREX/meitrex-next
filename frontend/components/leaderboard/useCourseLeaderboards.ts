import type { useCourseLeaderboardsQuery } from "@/__generated__/useCourseLeaderboardsQuery.graphql";
import type { LeaderboardPeriod } from "@/components/gamification-guard/useFeatures";
import { useEffect, useState } from "react";
import { fetchQuery, graphql, useRelayEnvironment } from "react-relay";
import { periodStart, toDateString } from "./periods";
import { type RankedUser, rankLeaderboard } from "./ranking";

const query = graphql`
  query useCourseLeaderboardsQuery(
    $courseId: ID!
    $week: String!
    $month: String!
    $epoch: String!
  ) {
    weekly: getWeeklyCourseLeaderboards(courseID: $courseId, date: $week) {
      id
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
    monthly: getMonthlyCourseLeaderboards(courseID: $courseId, date: $month) {
      id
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
    allTime: getAllTimeCourseLeaderboards(courseID: $courseId, date: $epoch) {
      id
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
`;

/** Only periods that the course uses and in which somebody has scored. */
export type CourseRankings = Partial<Record<LeaderboardPeriod, RankedUser[]>>;

/**
 * Current leaderboards of several courses by course id; undefined while they
 * load. A course whose leaderboards cannot be loaded is left out.
 */
export function useCourseLeaderboards(courseIds: readonly string[]) {
  const environment = useRelayEnvironment();
  const [rankings, setRankings] = useState<Map<string, CourseRankings>>();
  const ids = courseIds.join();

  useEffect(() => {
    let isStopped = false;

    async function load(courseId: string) {
      const data = await fetchQuery<useCourseLeaderboardsQuery>(
        environment,
        query,
        {
          courseId,
          week: toDateString(periodStart("WEEKLY")),
          month: toDateString(periodStart("MONTHLY")),
          epoch: toDateString(periodStart("ALL_TIME")),
        },
      ).toPromise();
      const all: CourseRankings = {
        WEEKLY: rankLeaderboard(data?.weekly?.at(-1)?.userScores),
        MONTHLY: rankLeaderboard(data?.monthly?.at(-1)?.userScores),
        ALL_TIME: rankLeaderboard(data?.allTime?.at(-1)?.userScores),
      };
      return [
        courseId,
        Object.fromEntries(
          Object.entries(all).filter(([, ranking]) => ranking.length > 0),
        ) as CourseRankings,
      ] as const;
    }

    Promise.allSettled(ids ? ids.split(",").map(load) : []).then((results) => {
      if (isStopped) return;
      setRankings(
        new Map(
          results.flatMap((result) =>
            result.status === "fulfilled" ? [result.value] : [],
          ),
        ),
      );
    });
    return () => {
      isStopped = true;
    };
  }, [environment, ids]);

  return rankings;
}
