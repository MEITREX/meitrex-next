import { formatNumber, plural } from "@/components/assignment/shared/format";
import ContentViewer from "@/components/forum/richTextEditor/ContentViewer";
import { Diagram } from "@/components/hylimo/Diagram";
import { Card } from "@/components/ui/Card";
import type { ReactNode } from "react";
import type { UmlExercise } from "./LecturerUmlPage";

/** Everything about the exercise itself; it is changed with "Edit". */
export function ExerciseTab({
  exercise,
  waitingDays,
}: {
  exercise: UmlExercise;
  /** Undefined if there can be only one attempt. */
  waitingDays: number | undefined;
}) {
  const description = <ContentViewer htmlContent={exercise.description} />;
  return (
    <div className="flex flex-col gap-6">
      <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-6 gap-y-2">
        <Fact label="Points">{exercise.totalPoints}</Fact>
        <Fact label="Needed to pass">
          {formatNumber((exercise.requiredPercentage ?? 0.5) * 100)} %
        </Fact>
        <Fact label="Attempts">
          {waitingDays === undefined
            ? "One per student"
            : waitingDays === 0
              ? "Any number"
              : `Any number, ${plural(waitingDays, "day")} apart`}
        </Fact>
        <Fact label="Solution">
          {exercise.showSolution
            ? "Students see it after they have submitted"
            : "Students don't see it"}
        </Fact>
      </dl>

      <Section title="Task">{description}</Section>
      <Section title="Grading rules">
        <p className="whitespace-pre-wrap wrap-anywhere">
          {exercise.gradingRules || (
            <span className="text-fg-muted">There are none.</span>
          )}
        </p>
      </Section>

      {exercise.tutorSolution ? (
        <Diagram
          title="Solution"
          value={exercise.tutorSolution.diagramCode}
          readOnly
          info={description}
        />
      ) : (
        <Section title="Solution">
          <p className="text-fg-muted">There is none.</p>
        </Section>
      )}
    </div>
  );
}

function Fact({ label, children }: { label: string; children: ReactNode }) {
  return (
    <>
      <dt className="text-fg-muted">{label}</dt>
      <dd>{children}</dd>
    </>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section>
      <h2 className="mb-2 text-[19px]/6 font-medium">{title}</h2>
      <Card>{children}</Card>
    </section>
  );
}
