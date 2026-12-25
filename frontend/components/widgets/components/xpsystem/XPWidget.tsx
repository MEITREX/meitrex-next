import type { XPWidgetQuery } from "@/__generated__/XPWidgetQuery.graphql";
import WidgetWrapper, {
  type WidgetProps,
} from "@/components/widgets/common/WidgetWrapper";
import { LinearProgress } from "@mui/material";
import { graphql, useLazyLoadQuery } from "react-relay";

/** What earns experience points, by the setting with the amount. */
const sources = [
  {
    setting: "mediaUnit",
    label: "Each minute of a video or page of a document",
  },
  { setting: "quizQuestion", label: "Each question of a quiz you pass" },
  { setting: "flashcard", label: "Each flashcard you learn" },
  {
    setting: "assignment",
    label: "Passing an exercise sheet, test or programming exercise",
  },
  {
    setting: "submission",
    label: "A submission, and each task solved at least by half",
  },
  { setting: "stage", label: "Completing a stage" },
  { setting: "chapter", label: "Completing a chapter" },
  { setting: "course", label: "Completing a course" },
  { setting: "achievement", label: "Earning an achievement" },
  { setting: "forumPost", label: "Posting in the forum" },
  { setting: "answerAccepted", label: "Having your answer accepted" },
];

export default function XPWidget({
  userId,
  publicSettings,
  feedback,
}: WidgetProps) {
  const { getUser } = useLazyLoadQuery<XPWidgetQuery>(
    graphql`
      query XPWidgetQuery($userId: ID!) {
        getUser(userID: $userId) {
          level
          requiredXP
          exceedingXP
        }
      }
    `,
    { userId },
    { fetchPolicy: "store-and-network" },
  );

  const user = getUser?.[0];
  const xp = Math.max(0, Math.round(user?.exceedingXP ?? 0));
  const xpForLevel = xp + Math.max(0, Math.round(user?.requiredXP ?? 0));

  // Administrators can change the amounts; 0 means no points for this.
  const amounts = new Map(
    publicSettings.map(({ key, value }) => [key, Number(value)]),
  );
  const rewarded = sources
    .map(({ setting, label }) => ({
      label,
      amount: amounts.get(`gamification.xp.${setting}`),
    }))
    .filter(({ amount }) => amount !== 0);

  return (
    <WidgetWrapper
      title="Experience points"
      linkHref="/profile/general"
      linkLabel="Profile"
      feedback={feedback}
    >
      <div className="mb-1 flex justify-between gap-2 text-sm">
        <span className="font-medium">Level {user?.level ?? 0}</span>
        <span className="text-fg-muted">
          {xp} of {xpForLevel} XP
        </span>
      </div>
      <LinearProgress
        variant="determinate"
        aria-label="Progress to the next level"
        value={xpForLevel > 0 ? Math.min(100, (xp / xpForLevel) * 100) : 100}
      />
      <h3 className="mt-4 mb-1 text-sm font-medium">What earns points</h3>
      <ul className="divide-y divide-line text-sm">
        {rewarded.map(({ label, amount }) => (
          <li key={label} className="flex justify-between gap-3 py-1.5">
            {label}
            {amount !== undefined && (
              <span className="flex-none text-fg-muted">+{amount}</span>
            )}
          </li>
        ))}
      </ul>
    </WidgetWrapper>
  );
}
