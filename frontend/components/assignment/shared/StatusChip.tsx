import {
  CancelOutlined,
  CheckCircleOutlined,
  EditOutlined,
  HourglassEmptyOutlined,
  RemoveCircleOutlineOutlined,
} from "@mui/icons-material";

const looks = {
  passed: {
    label: "Passed",
    icon: CheckCircleOutlined,
    className: "bg-success-soft text-success",
  },
  failed: {
    label: "Not passed",
    icon: CancelOutlined,
    className: "bg-error-soft text-error",
  },
  waiting: {
    label: "Not graded",
    icon: HourglassEmptyOutlined,
    className: "bg-warning-soft text-warning",
  },
  draft: {
    label: "Draft",
    icon: EditOutlined,
    className: "bg-info-soft text-info",
  },
  none: {
    label: "Nothing yet",
    icon: RemoveCircleOutlineOutlined,
    className: "bg-surface-muted text-fg-muted",
  },
} as const;

export type ResultStatus = keyof typeof looks;

/** Says how a piece of work stands, with an icon and a word. */
export function StatusChip({
  status,
  children,
}: {
  status: ResultStatus;
  /** Replaces the usual word. */
  children?: string;
}) {
  const { label, icon: Icon, className } = looks[status];
  return (
    <span
      className={`inline-flex w-fit items-center gap-1 rounded-full px-2 py-1 text-xs font-medium whitespace-nowrap ${className}`}
    >
      <Icon aria-hidden sx={{ fontSize: 16 }} />
      {children ?? label}
    </span>
  );
}
