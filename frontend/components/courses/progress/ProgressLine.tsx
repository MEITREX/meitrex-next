import { EmojiEventsOutlined } from "@mui/icons-material";
import { LinearProgress } from "@mui/material";
import { useEffect, useState } from "react";
import type { Progress } from "./knowledgeAreas";

/** Name, value and bar of an area or skill, for use inside a button. */
export function ProgressLine({
  progress: { name, value, average, participants, isLocked, tasks },
  previousValue = value,
  showsAverage,
  isLarge = false,
}: {
  progress: Progress;
  previousValue?: number;
  showsAverage: boolean;
  isLarge?: boolean;
}) {
  const percent = Math.floor(value);
  const gain = percent - Math.floor(previousValue);
  // Starts at the old value, so that the bar moves to the new one.
  const [shown, setShown] = useState(previousValue);
  useEffect(() => {
    const frame = requestAnimationFrame(() => setShown(value));
    return () => cancelAnimationFrame(frame);
  }, [value]);
  const isLate = tasks.some(({ isUrgent }) => isUrgent);

  return (
    <span className="flex min-w-0 grow flex-col gap-1.5">
      <span className="flex items-baseline justify-between gap-3">
        <span
          className={`min-w-0 font-medium wrap-anywhere ${isLarge ? "text-[17px]/6" : "text-[15px]/5"}`}
        >
          {name}
        </span>
        {!isLocked && (
          <span className="flex flex-none items-center gap-1 text-sm font-bold">
            {percent === 100 && (
              <EmojiEventsOutlined
                fontSize="small"
                className="text-warning"
                titleAccess="Mastered"
              />
            )}
            {gain > 0 && (
              <span className="font-normal text-success">+{gain}</span>
            )}
            {percent}%
          </span>
        )}
      </span>
      {!isLocked && (
        <span className="relative block">
          <LinearProgress
            variant="determinate"
            value={shown}
            aria-hidden
            sx={{ height: isLarge ? 10 : 8, borderRadius: 5 }}
          />
          {showsAverage && average !== null && (
            <span
              className="absolute -inset-y-1 w-1 -translate-x-1/2 rounded-full bg-fg"
              style={{ left: `${average}%` }}
            />
          )}
        </span>
      )}
      <span className="text-[13px]/[18px] text-fg-muted">
        {isLocked
          ? "Not open yet"
          : tasks.length === 0
            ? "No open tasks"
            : tasks.length === 1
              ? "1 open task"
              : `${tasks.length} open tasks`}
        {isLate && ", some planned for earlier"}
        {showsAverage &&
          !isLocked &&
          average !== null &&
          `, average ${Math.round(average)}% (${participants}+ people)`}
      </span>
    </span>
  );
}
