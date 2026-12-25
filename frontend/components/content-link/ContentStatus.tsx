import {
  formatDay,
  formatDayAndTime,
  isPast,
  suggestedText,
} from "@/components/courses/shared/dates";
import {
  CheckRounded,
  EventOutlined,
  LockOutlined,
  ReplayRounded,
} from "@mui/icons-material";
import type { ReactNode } from "react";

const iconSize = { fontSize: 16 };

/**
 * Where the student stands with a content: done, planned, due, to
 * repeat or locked.
 */
export function ContentStatus({
  isLocked,
  isLearned,
  isDueForReview,
  suggestedDate,
  dueDate,
  isNext,
}: {
  isLocked: boolean;
  isLearned: boolean;
  isDueForReview: boolean;
  /** When the lecturer suggests to do it. */
  suggestedDate: string;
  /** When it has to be handed in. */
  dueDate?: string | null;
  isNext: boolean;
}) {
  if (isLocked) {
    return (
      <Status className="text-fg-muted" icon={<LockOutlined sx={iconSize} />}>
        Locked
      </Status>
    );
  }
  if (isNext) {
    return (
      <span className="rounded-full bg-primary px-2.5 py-1 text-[13px]/[18px] font-medium whitespace-nowrap text-on-primary">
        Next up
      </span>
    );
  }
  if (isLearned) {
    return isDueForReview ? (
      <Status
        className="rounded-full bg-warning-soft px-2.5 py-1 text-warning"
        icon={<ReplayRounded sx={iconSize} />}
      >
        Repeat
      </Status>
    ) : (
      <Status className="text-success" icon={<CheckRounded sx={iconSize} />}>
        Done
      </Status>
    );
  }
  if (dueDate) {
    return isPast(dueDate) ? (
      <Status className="text-fg-muted" icon={<EventOutlined sx={iconSize} />}>
        Was due {formatDay(dueDate)}
      </Status>
    ) : (
      <Status className="text-fg-muted" icon={<EventOutlined sx={iconSize} />}>
        Due {formatDayAndTime(dueDate)}
      </Status>
    );
  }
  return (
    <Status className="text-fg-muted" icon={<EventOutlined sx={iconSize} />}>
      {suggestedText(suggestedDate)}
    </Status>
  );
}

function Status({
  className,
  icon,
  children,
}: {
  className: string;
  icon: ReactNode;
  children: ReactNode;
}) {
  return (
    <span
      className={`inline-flex items-center gap-1 text-[13px]/[18px] font-medium whitespace-nowrap ${className}`}
    >
      {icon}
      <span>{children}</span>
    </span>
  );
}
