import { formatDateTime } from "@/components/assignment/shared/format";
import { useIsOver } from "@/components/assignment/shared/useIsOver";
import { useUnsavedGuard } from "@/components/assignment/shared/useUnsavedGuard";
import { useCourseData } from "@/components/courses/context/CourseDataContext";
import ContentViewer from "@/components/forum/richTextEditor/ContentViewer";
import { Diagram } from "@/components/hylimo/Diagram";
import { usePublicSettings } from "@/src/publicSettings";
import { Card } from "@/components/ui/Card";
import { PageHeader } from "@/components/ui/PageHeader";
import { useConfirmation } from "@/src/useConfirmation";
import { Alert, Button, LinearProgress } from "@mui/material";
import { useState } from "react";
import toast from "react-hot-toast";
import { latestSubmitted, stateOf } from "../model";
import { UmlResult } from "../UmlResult";
import { AttemptBar } from "./AttemptBar";
import { InvalidDiagramError, messageOf, useAttempts } from "./useAttempts";

const DAY_MS = 24 * 60 * 60 * 1000;

/** Where students draw a diagram, submit it, and read the feedback. */
export function StudentUmlPage({
  courseId,
  assessmentId,
}: {
  courseId: string;
  assessmentId: string;
}) {
  const { currentUserInfo } = useCourseData();
  const confirm = useConfirmation();
  const { isOn } = usePublicSettings(courseId);
  const work = useAttempts(assessmentId, currentUserInfo.id);
  const { exercise, content, attempts, selected, waitingDays } = work;
  const [isWorking, setWorking] = useState<"save" | "submit" | "start" | null>(
    null,
  );
  const [problem, setProblem] = useState<{ title: string; message: string }>();
  const [showsSolution, setShowsSolution] = useState(false);

  useUnsavedGuard(work.hasUnsaved, "Your diagram is not saved.");

  const lastSubmitted = latestSubmitted(attempts)?.submittedAt;
  const canRepeat = waitingDays !== undefined;
  const nextAttemptAt = new Date(
    lastSubmitted && canRepeat
      ? new Date(lastSubmitted).getTime() + waitingDays * DAY_MS
      : 0,
  ).toISOString();
  const mayStart = useIsOver(nextAttemptAt) || work.isTutor;
  const isLocked = !content?.isAvailableToBeWorkedOn && !work.isTutor;
  const state = stateOf(selected);
  const tutorSolution = lastSubmitted && exercise.tutorSolution?.diagramCode;

  async function run(
    kind: "save" | "submit" | "start",
    action: () => Promise<unknown>,
    failure: string,
  ) {
    setWorking(kind);
    setProblem(undefined);
    try {
      await action();
      return true;
    } catch (error) {
      setProblem({
        title:
          error instanceof InvalidDiagramError
            ? "Not submitted, because the diagram has a mistake"
            : failure,
        message: messageOf(error),
      });
      return false;
    } finally {
      setWorking(null);
    }
  }

  const save = () => run("save", work.save, "Not saved");

  async function submit() {
    const isSure =
      canRepeat ||
      (await confirm({
        title: "Submit your diagram?",
        message: "You can submit only once, and not change it afterwards.",
        confirmText: "Submit",
      }));
    if (!isSure) return;
    await run(
      "submit",
      async () => {
        const saved = await work.submit();
        toast.success(
          saved && stateOf(saved) === "evaluating"
            ? "Submitted. You get a notification when the feedback is ready."
            : "Submitted. A tutor will grade it.",
        );
      },
      "Not submitted",
    );
  }

  async function select(id: string) {
    // as if the draft were a document that is left
    if (work.hasUnsaved && work.isEditable && !isLocked && !(await save())) {
      return;
    }
    work.select(id);
  }

  async function evaluateAgain() {
    try {
      await work.evaluateAgain();
      toast.success("You get a notification when the feedback is ready.");
    } catch (error) {
      toast.error(messageOf(error));
    }
  }

  const description = <ContentViewer htmlContent={exercise.description} />;

  return (
    <main>
      <PageHeader
        title={content?.metadata.name ?? "UML exercise"}
        subtitle={
          canRepeat ? "You can submit several attempts" : "One attempt only"
        }
        back={{ href: `/courses/${courseId}`, label: "Course" }}
      />

      <div className="flex flex-col gap-5">
        {exercise.description.trim() && <Card muted>{description}</Card>}

        {isLocked && (
          <Alert severity="info">
            This exercise is still locked, so nothing can be saved or submitted.
            Finish the contents before it, or wait until its chapter starts.
          </Alert>
        )}

        <AttemptBar
          attempts={attempts}
          selected={selected}
          scoring={exercise}
          hasUnsaved={work.hasUnsaved}
          newAttempt={canRepeat ? (mayStart ? "possible" : "tooEarly") : null}
          isWorking={isWorking}
          isLocked={isLocked}
          onSelect={select}
          onSave={save}
          onSubmit={submit}
          onStart={(fromPrevious) =>
            run(
              "start",
              () => work.start(fromPrevious),
              "No new attempt started",
            )
          }
        />

        {problem && (
          <Alert severity="error" onClose={() => setProblem(undefined)}>
            <p className="font-medium">{problem.title}</p>
            <p className="whitespace-pre-line wrap-anywhere">
              {problem.message}
            </p>
          </Alert>
        )}

        {lastSubmitted && !work.isEditable && canRepeat && !mayStart && (
          <p className="text-sm text-fg-muted">
            You can start your next attempt from {formatDateTime(nextAttemptAt)}
            .
          </p>
        )}

        {state === "evaluating" && (
          <Card muted role="status">
            <p className="font-medium">Your diagram is being evaluated</p>
            <p className="mb-3 text-sm text-fg-muted">
              You can leave this page. You get a notification when the feedback
              is ready.
            </p>
            <LinearProgress aria-label="Evaluation" />
          </Card>
        )}
        {state === "failed" && (
          <Alert
            severity="warning"
            action={
              // the server evaluates only the last one
              isOn("ai.enabled") &&
              selected === latestSubmitted(attempts) && (
                <Button
                  color="inherit"
                  disabled={work.isBusy}
                  onClick={evaluateAgain}
                >
                  Try again
                </Button>
              )
            }
          >
            The automatic evaluation failed. Your diagram is submitted, and a
            tutor can still grade it.
          </Alert>
        )}
        {state === "waiting" && (
          <Alert severity="info">
            Submitted. The result appears here once a tutor has graded it.
          </Alert>
        )}
        {state === "graded" && selected?.feedback && (
          <UmlResult feedback={selected.feedback} scoring={exercise} />
        )}

        <Diagram
          title="Your diagram"
          value={work.code}
          onChange={work.edit}
          readOnly={!work.isEditable}
          info={description}
        />

        {tutorSolution && (
          <section>
            <Button
              variant="outlined"
              aria-expanded={showsSolution}
              onClick={() => setShowsSolution((old) => !old)}
            >
              {showsSolution ? "Hide the solution" : "Show the solution"}
            </Button>
            {showsSolution && (
              <div className="mt-3">
                <Diagram title="Solution" value={tutorSolution} readOnly />
              </div>
            )}
          </section>
        )}
      </div>
    </main>
  );
}
