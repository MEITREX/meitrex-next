import type { LeaderboardWidgetQuery } from "@/__generated__/LeaderboardWidgetQuery.graphql";
import { LeaderboardRows } from "@/components/leaderboard/LeaderboardRows";
import { periodStart, toDateString } from "@/components/leaderboard/periods";
import { excerpt, rankLeaderboard } from "@/components/leaderboard/ranking";
import WidgetWrapper, {
  WidgetMessage,
  type WidgetProps,
} from "@/components/widgets/common/WidgetWrapper";
import { graphql, useLazyLoadQuery } from "react-relay";

/** The best three of the week, and the places around the user. */
export default function LeaderboardWidget({
  userId,
  courseId,
  feedback,
}: WidgetProps) {
  const monday = toDateString(periodStart("WEEKLY"));
  const { weekly } = useLazyLoadQuery<LeaderboardWidgetQuery>(
    graphql`
      query LeaderboardWidgetQuery($courseId: ID!, $date: String!) {
        weekly: getWeeklyCourseLeaderboards(courseID: $courseId, date: $date) {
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
    { courseId, date: monday },
    { fetchPolicy: "store-and-network" },
  );
  const ranking = rankLeaderboard(
    weekly?.find(({ startDate }) => startDate === monday)?.userScores,
  );

  return (
    <WidgetWrapper
      title="Leaderboard this week"
      linkHref={`/courses/${courseId}/leaderboard`}
      linkLabel="Show all"
      feedback={feedback}
    >
      {ranking.length > 0 ? (
        <LeaderboardRows
          ranking={excerpt(ranking, userId)}
          highlightUserId={userId}
          // Leaves more room for the names.
          unit=""
        />
      ) : (
        <WidgetMessage>Nobody has points this week yet.</WidgetMessage>
      )}
    </WidgetWrapper>
  );
}
