import type { pageOwnAchievementsQuery } from "@/__generated__/pageOwnAchievementsQuery.graphql";
import { FeatureRoute } from "@/components/gamification-guard/FeatureRoute";
import { AchievementOverview } from "@/components/profile/achievements/AchievementOverview";
import { graphql, useLazyLoadQuery } from "react-relay";

export default function AchievementsPage() {
  const { currentUserInfo } = useLazyLoadQuery<pageOwnAchievementsQuery>(
    graphql`
      query pageOwnAchievementsQuery {
        currentUserInfo {
          id
        }
      }
    `,
    {},
  );

  return (
    <FeatureRoute feature="achievements">
      <AchievementOverview userId={currentUserInfo.id} isOwn />
    </FeatureRoute>
  );
}
