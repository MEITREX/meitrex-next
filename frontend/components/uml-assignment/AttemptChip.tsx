import { StatusChip } from "../assignment/shared/StatusChip";
import { type Attempt, isPassed, type Scoring, stateOf } from "./model";

/** How an attempt stands, in a word. */
export function AttemptChip({
  attempt,
  scoring,
}: {
  attempt: Attempt | undefined;
  scoring: Scoring;
}) {
  switch (stateOf(attempt)) {
    case "draft":
      return <StatusChip status="draft" />;
    case "evaluating":
      return <StatusChip status="waiting">Being evaluated</StatusChip>;
    case "failed":
      return <StatusChip status="waiting">Evaluation failed</StatusChip>;
    case "waiting":
      return <StatusChip status="waiting" />;
    case "graded":
      if (attempt!.feedback!.provisional) {
        return <StatusChip status="waiting">Not confirmed</StatusChip>;
      }
      return (
        <StatusChip
          status={
            isPassed(attempt!.feedback!.points, scoring) ? "passed" : "failed"
          }
        />
      );
  }
}
