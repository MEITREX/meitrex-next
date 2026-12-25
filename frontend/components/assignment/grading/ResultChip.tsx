import { StatusChip } from "../shared/StatusChip";
import type { RowSummary } from "./model";

/** Passed, not passed, or how much is still missing. */
export function ResultChip({
  summary: { status, graded },
  columnCount,
}: {
  summary: RowSummary;
  columnCount: number;
}) {
  switch (status) {
    case "passed":
    case "failed":
      return <StatusChip status={status} />;
    case "incomplete":
      return (
        <StatusChip status="waiting">{`${graded} of ${columnCount} graded`}</StatusChip>
      );
    case "ungraded":
      return <StatusChip status="none">Not graded</StatusChip>;
  }
}
