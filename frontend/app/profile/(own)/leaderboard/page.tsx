import { FeatureRoute } from "@/components/gamification-guard/FeatureRoute";
import { LeaderboardPositions } from "@/components/leaderboard/LeaderboardPositions";

export default function LeaderboardPage() {
  return (
    <FeatureRoute feature="leaderboards">
      <LeaderboardPositions />
    </FeatureRoute>
  );
}
