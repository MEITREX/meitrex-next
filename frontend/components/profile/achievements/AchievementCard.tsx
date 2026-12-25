import { CheckCircle } from "@mui/icons-material";
import { LinearProgress } from "@mui/material";
import { AchievementPicture } from "./AchievementPicture";
import type { Achievement } from "./types";

export default function AchievementCard({
  achievement,
  showProgress = false,
  onClick,
  compact = false,
}: {
  achievement: Achievement;
  showProgress?: boolean;
  onClick?: () => void;
  /** One line without the description. */
  compact?: boolean;
}) {
  const { name, description, completed } = achievement;
  const required = achievement.requiredCount ?? 0;
  const done = achievement.completedCount ?? 0;
  const Component = onClick ? "button" : "div";

  return (
    <Component
      type={onClick ? "button" : undefined}
      aria-haspopup={onClick ? "dialog" : undefined}
      onClick={onClick}
      className={`flex h-full min-h-tap w-full min-w-0 items-center rounded-card border border-line-strong bg-surface text-left text-fg ${
        compact ? "gap-2 p-2" : "gap-3 p-3 sm:p-4"
      } ${onClick ? "cursor-pointer hover:bg-surface-hover" : ""}`}
    >
      <AchievementPicture
        name={name}
        completed={completed}
        size={compact ? 40 : 60}
      />
      <span className="block min-w-0 grow">
        <span
          className={`flex items-center gap-1.5 font-medium ${compact ? "text-sm" : ""}`}
        >
          <span className={compact ? "truncate" : "wrap-anywhere"}>{name}</span>
          {completed && (
            <CheckCircle
              titleAccess="Completed"
              color="success"
              sx={{ fontSize: 18, flex: "none" }}
            />
          )}
        </span>
        {!compact && (
          <span className="line-clamp-2 text-sm text-fg-muted">
            {description}
          </span>
        )}
        {showProgress && required > 0 && (
          <span className="mt-1.5 flex items-center gap-2 text-[13px]/[18px] text-fg-muted tabular-nums">
            <LinearProgress
              variant="determinate"
              aria-label="Progress"
              value={Math.min(100, (done / required) * 100)}
              sx={{ flexGrow: 1 }}
            />
            {done} of {required}
          </span>
        )}
      </span>
    </Component>
  );
}
