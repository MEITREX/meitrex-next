import type { PlayerTypeSurveyPromptQuery } from "@/__generated__/PlayerTypeSurveyPromptQuery.graphql";
import SurveyPopup from "@/components/gamification/player-hexad-type-survey/PlayerTypeSurvey";
import { useSearchParams } from "@/src/navigation";
import { Suspense } from "react";
import { ErrorBoundary } from "react-error-boundary";
import { graphql, useLazyLoadQuery } from "react-relay";

/**
 * Asks students for the player type survey until they have answered or skipped
 * it. The address "/?resumeSurvey=1" opens it again.
 */
export function PlayerTypeSurveyPrompt({ userId }: { userId: string }) {
  return (
    // The dashboard must work without the survey.
    <ErrorBoundary fallback={null}>
      <Suspense fallback={null}>
        <Prompt userId={userId} />
      </Suspense>
    </ErrorBoundary>
  );
}

function Prompt({ userId }: { userId: string }) {
  const isResumed = useSearchParams().get("resumeSurvey") === "1";
  const { PlayerHexadScoreExists } =
    useLazyLoadQuery<PlayerTypeSurveyPromptQuery>(
      graphql`
        query PlayerTypeSurveyPromptQuery($userId: UUID!) {
          PlayerHexadScoreExists(userId: $userId)
        }
      `,
      { userId },
      { fetchPolicy: "network-only" },
    );

  return isResumed || !PlayerHexadScoreExists ? (
    <SurveyPopup id={userId} isVoluntary={PlayerHexadScoreExists} />
  ) : null;
}
