import type { LeaderboardPositionsQuery } from "@/__generated__/LeaderboardPositionsQuery.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { LoadingState } from "@/components/ui/LoadingState";
import { EmojiEventsOutlined } from "@mui/icons-material";
import { graphql, useLazyLoadQuery } from "react-relay";
import { PositionCard } from "./PositionCard";
import { useCourseLeaderboards } from "./useCourseLeaderboards";

/**
 * Where a user stands in the leaderboards of the signed-in user's courses.
 * Without `userId` it is about the signed-in user.
 */
export function LeaderboardPositions({ userId }: { userId?: string }) {
  const { currentUserInfo } = useLazyLoadQuery<LeaderboardPositionsQuery>(
    graphql`
      query LeaderboardPositionsQuery {
        currentUserInfo {
          id
          courseMemberships {
            courseId
            course {
              id
              title
            }
          }
        }
      }
    `,
    {},
  );
  const shownUserId = userId ?? currentUserInfo.id;
  const isOwn = shownUserId === currentUserInfo.id;

  const rankings = useCourseLeaderboards(
    currentUserInfo.courseMemberships.map(({ courseId }) => courseId),
  );
  if (!rankings) return <LoadingState />;

  const cards = currentUserInfo.courseMemberships.flatMap(({ course }) => {
    const courseRankings = rankings.get(course.id) ?? {};
    const takesPart = Object.values(courseRankings).some((ranking) =>
      ranking.some((entry) => entry.userId === shownUserId),
    );
    return takesPart ? [{ course, rankings: courseRankings }] : [];
  });

  if (cards.length === 0) {
    return (
      <EmptyState title="No positions yet" icon={<EmojiEventsOutlined />}>
        {isOwn
          ? "Finish a quiz, an exercise sheet or a set of flashcards to appear on the leaderboard of a course."
          : "You share no leaderboard with this user."}
      </EmptyState>
    );
  }
  return (
    <div className="grid gap-4 xl:grid-cols-2">
      {cards.map(({ course, rankings }) => (
        <PositionCard
          key={course.id}
          course={course}
          rankings={rankings}
          userId={shownUserId}
          viewerId={currentUserInfo.id}
        />
      ))}
    </div>
  );
}
