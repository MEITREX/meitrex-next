import { SurveyDialog } from "@/components/gamification/player-hexad-type-survey/SurveyDialog";
import {
  RESULT_EXPLANATION,
  SurveyResult,
} from "@/components/gamification/player-hexad-type-survey/SurveyResult";
import { usePlayerTypes } from "@/components/gamification/player-hexad-type-survey/usePlayerTypes";
import { Card } from "@/components/ui/Card";
import { Button } from "@mui/material";
import { useState } from "react";

/** The result of the survey, or an invitation to answer it. */
export function PlayerTypeCard() {
  const { userId, isAnswered, scores } = usePlayerTypes();
  /** Set when it opens: sending the answers must not change its texts. */
  const [survey, setSurvey] = useState<{ isRepeat: boolean }>();
  const openSurvey = () => setSurvey({ isRepeat: isAnswered });

  return (
    <>
      {isAnswered ? (
        <Card as="section" className="mt-6">
          <h2 className="text-base font-medium">Your player types</h2>
          <p className="mt-1 mb-4 text-fg-muted">
            {RESULT_EXPLANATION} The tutor may adapt its answers to your mix as
            well. No other user can see your result.
          </p>
          <SurveyResult scores={scores} />
          <div className="mt-5 border-t border-line pt-4">
            <p className="mb-3 text-sm text-fg-muted">
              Does this no longer fit? New answers replace the old ones, and
              your feedback on recommendations starts afresh.
            </p>
            <Button variant="outlined" onClick={openSurvey}>
              Answer again
            </Button>
          </div>
        </Card>
      ) : (
        <Card muted as="section" className="mt-6">
          <h2 className="text-base font-medium">Find your player type</h2>
          <p className="mt-1 mb-3 text-fg-muted">
            A short survey shows which game elements suit you.
          </p>
          <Button variant="outlined" onClick={openSurvey}>
            Start the survey
          </Button>
        </Card>
      )}
      {survey && (
        <SurveyDialog
          userId={userId}
          isVoluntary
          isRepeat={survey.isRepeat}
          onClose={() => setSurvey(undefined)}
        />
      )}
    </>
  );
}
