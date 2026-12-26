import type { RulesFragment$key } from "@/__generated__/RulesFragment.graphql";
import type { ReactNode } from "react";
import { graphql, useFragment } from "react-relay";
import { formatDate, formatNumber, fromNow, isPast, plural } from "../format";
import { useClock } from "../useDates";

const DEFAULT_REQUIRED_PERCENTAGE = 0.5;

/** Due date and how submissions count, in words. */
export function Rules({
  _assignment,
  dueDate,
}: {
  _assignment: RulesFragment$key;
  /** The date that holds for this student. */
  dueDate: string | null | undefined;
}) {
  const { programmingExercise: exercise, requiredPercentage } = useFragment(
    graphql`
      fragment RulesFragment on Assignment {
        requiredPercentage
        programmingExercise {
          totalCredits
          dueDate
          scoring
          policy {
            kind
            limit
            penalty
          }
          hiddenTestCount
          myParticipation {
            id
            submissionCount
          }
        }
      }
    `,
    _assignment,
  );
  useClock();
  if (!exercise) return null;
  const { policy, totalCredits, hiddenTestCount } = exercise;
  const used = exercise.myParticipation?.submissionCount ?? 0;
  const share = requiredPercentage ?? DEFAULT_REQUIRED_PERCENTAGE;
  const isExtended =
    !!dueDate &&
    !!exercise.dueDate &&
    Date.parse(dueDate) > Date.parse(exercise.dueDate);

  return (
    <section aria-labelledby="rules" className="flex flex-col gap-2">
      <h2 id="rules" className="text-[19px]/6 font-medium">
        Hand-in rules
      </h2>
      <dl className="grid gap-x-6 gap-y-2 sm:grid-cols-[max-content_minmax(0,1fr)]">
        <Rule name="Due date">
          {dueDate
            ? `${formatDate(dueDate)}, ${isPast(dueDate) ? "over" : fromNow(dueDate)}`
            : "None"}
          {isExtended && " (extended for you)"}
        </Rule>
        <Rule name="How to hand in">
          Commit your changes and push them to the branch <code>main</code>.
          Every push is built and tested.
        </Rule>
        <Rule name="Number of hand-ins">
          {policy.kind === "LOCK" && policy.limit != null
            ? `At most ${formatNumber(policy.limit)}. You have used ${formatNumber(used)}.`
            : policy.kind === "PENALTY" && policy.limit != null
              ? `${formatNumber(policy.limit)} without a deduction. Each further one costs ${plural(policy.penalty ?? 0, "point")}. You have used ${formatNumber(used)}.`
              : `As many as you like. So far ${formatNumber(used)}.`}
        </Rule>
        <Rule name="What counts">
          {exercise.scoring === "BEST"
            ? "Your best hand-in."
            : "Your latest hand-in that was tested."}
        </Rule>
        <Rule name="To pass">
          {formatNumber(share * totalCredits)} of{" "}
          {plural(totalCredits, "point")} ({formatNumber(share * 100)}%)
        </Rule>
        {hiddenTestCount > 0 && (
          <Rule name="Hidden tests">
            {plural(hiddenTestCount, "test")}{" "}
            {hiddenTestCount === 1 ? "counts" : "count"}, too. You see the
            results after the due date, once nobody can hand in any more and the
            last builds are done.
          </Rule>
        )}
      </dl>
    </section>
  );
}

function Rule({ name, children }: { name: string; children: ReactNode }) {
  return (
    <div className="contents">
      <dt className="text-fg-muted">{name}</dt>
      <dd className="max-sm:-mt-2">{children}</dd>
    </div>
  );
}
