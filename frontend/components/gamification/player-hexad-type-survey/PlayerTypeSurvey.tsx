import GamificationGuard from "@/components/gamification-guard/GamificationGuard";
import { useState } from "react";
import { SurveyDialog } from "./SurveyDialog";
import { usePlayerTypes } from "./usePlayerTypes";

/**
 * Asks for a nickname, if there is none yet, and for the player type, unless
 * the user has answered already or player types are switched off.
 */
export default function SurveyPopup({
  id,
  isVoluntary = false,
}: {
  id: string;
  /** The user has skipped the survey before and opened it again. */
  isVoluntary?: boolean;
}) {
  return (
    <GamificationGuard feature="playerTypes">
      <Survey userId={id} isVoluntary={isVoluntary} />
    </GamificationGuard>
  );
}

function Survey({
  userId,
  isVoluntary,
}: {
  userId: string;
  isVoluntary: boolean;
}) {
  const { nickname, isAnswered } = usePlayerTypes();
  // Read once: sending the answers must not close the last page.
  const [isOpen, setOpen] = useState(!isAnswered);

  return isOpen ? (
    <SurveyDialog
      userId={userId}
      asksForNickname={!nickname && !isVoluntary}
      isVoluntary={isVoluntary}
      onClose={() => setOpen(false)}
    />
  ) : null;
}
