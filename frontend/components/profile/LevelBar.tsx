import { LinearProgress } from "@mui/material";

/** There are pictures for the levels up to this one. */
const HIGHEST_PICTURE = 200;

export function LevelBar({
  level,
  xp,
  xpForLevel,
}: {
  level: number;
  /** Points since the last level-up. */
  xp: number;
  /** Points from the last level-up to the next; 0 on the highest level. */
  xpForLevel: number;
}) {
  const picture = Math.max(0, Math.min(HIGHEST_PICTURE, level));

  return (
    <div className="mt-2 flex items-center gap-3">
      <img src={`/levels/level_${picture}.svg`} alt="" width={44} height={44} />
      <div className="min-w-0 grow">
        <div className="mb-1 flex flex-wrap justify-between gap-x-3 text-sm">
          <span className="font-medium">Level {level}</span>
          <span className="text-fg-muted">
            {xpForLevel > xp
              ? `${xp.toLocaleString("en")} of ${xpForLevel.toLocaleString("en")} XP`
              : "Highest level"}
          </span>
        </div>
        <LinearProgress
          variant="determinate"
          aria-label="Progress to the next level"
          value={
            xpForLevel > 0
              ? Math.max(0, Math.min(100, (xp / xpForLevel) * 100))
              : 100
          }
        />
      </div>
    </div>
  );
}
