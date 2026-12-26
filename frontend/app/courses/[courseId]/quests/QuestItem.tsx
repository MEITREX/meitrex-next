import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { Coins } from "@/components/items/Coins";
import { Card } from "@/components/ui/Card";
import { CheckCircle } from "@mui/icons-material";
import { LinearProgress } from "@mui/material";

type Quest = {
  id: string;
  name: string;
  description: string;
  rewardPoints: number;
  completed: boolean;
  completedCount: number | null | undefined;
  requiredCount: number | null | undefined;
};

/** Today's quests in a course; nothing if there are none or quests are off. */
export default function QuestList({
  questsProp,
  streak,
}: {
  questsProp: readonly Quest[];
  /** What the rewards are multiplied with because of completed days. */
  streak: number;
}) {
  // coins cannot be switched off for a single course
  const { quests, items } = useFeatures();
  if (!quests || questsProp.length === 0) return null;
  // those who teach the course get nothing for its quests
  const hasCoins =
    items && questsProp.some(({ rewardPoints }) => rewardPoints > 0);

  return (
    <section aria-labelledby="quests-title">
      <div className="mb-3 flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
        <h2 id="quests-title" className="text-[19px]/6 font-medium">
          Daily quests
        </h2>
        {hasCoins && (
          <p className="text-sm text-fg-muted">
            Reward ×{streak.toLocaleString("en")}. It grows with every day in a
            row on which you complete all quests.
          </p>
        )}
      </div>
      <ul className="m-0 grid list-none gap-3 p-0 sm:grid-cols-2 lg:grid-cols-3">
        {questsProp.map((quest) => (
          <QuestCard key={quest.id} quest={quest} hasCoins={hasCoins} />
        ))}
      </ul>
    </section>
  );
}

function QuestCard({ quest, hasCoins }: { quest: Quest; hasCoins: boolean }) {
  const { name, description, rewardPoints, completed } = quest;
  const required = quest.requiredCount ?? 0;
  const done = Math.min(quest.completedCount ?? 0, required);

  return (
    <Card as="li" className="flex flex-col gap-1.5">
      <div className="flex items-start justify-between gap-3">
        <h3 className="min-w-0 text-base font-medium wrap-anywhere">{name}</h3>
        {completed ? (
          <span className="flex flex-none items-center gap-1 text-sm font-medium text-success">
            <CheckCircle sx={{ fontSize: 18 }} />
            Done
          </span>
        ) : (
          hasCoins && (
            <span className="flex-none text-sm font-medium">
              <Coins amount={rewardPoints} />
            </span>
          )
        )}
      </div>
      <p className="text-sm text-fg-muted wrap-anywhere">{description}</p>
      {required > 0 && !completed && (
        <div className="mt-auto flex items-center gap-2 pt-1.5 text-[13px]/[18px] text-fg-muted tabular-nums">
          <LinearProgress
            variant="determinate"
            aria-label="Progress"
            value={(done / required) * 100}
            sx={{ flexGrow: 1 }}
          />
          {done} of {required}
        </div>
      )}
    </Card>
  );
}
