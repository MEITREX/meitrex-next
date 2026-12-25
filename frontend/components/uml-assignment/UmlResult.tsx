import ContentViewer from "@/components/forum/richTextEditor/ContentViewer";
import { Card } from "@/components/ui/Card";
import { formatNumber, plural } from "../assignment/shared/format";
import { StatusChip } from "../assignment/shared/StatusChip";
import { type Feedback, isPassed, type Scoring } from "./model";

/** Points and comment of one graded attempt. */
export function UmlResult({
  feedback: { points, comment, gradedByTutor, provisional },
  scoring,
}: {
  feedback: Feedback;
  scoring: Scoring;
}) {
  const { totalPoints, requiredPercentage } = scoring;
  const percent =
    totalPoints > 0 ? Math.round((points / totalPoints) * 100) : 0;
  return (
    <Card muted as="section">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-[19px]/6 font-medium">
          {points} of {plural(totalPoints, "point")} ({percent} %)
        </h3>
        {provisional ? (
          <StatusChip status="waiting">Provisional</StatusChip>
        ) : (
          <StatusChip
            status={isPassed(points, scoring) ? "passed" : "failed"}
          />
        )}
      </div>
      <p className="mt-1 text-sm text-fg-muted">
        {gradedByTutor
          ? "Graded by a tutor."
          : "Graded automatically, so there can be mistakes."}{" "}
        {provisional &&
          "The points are provisional and don't count until a tutor confirms them. "}
        {formatNumber((requiredPercentage ?? 0.5) * 100)} % are needed to pass.
      </p>
      {comment.trim() && (
        <div className="mt-3 border-t border-line-strong pt-3 wrap-anywhere">
          <ContentViewer htmlContent={comment} />
        </div>
      )}
    </Card>
  );
}
