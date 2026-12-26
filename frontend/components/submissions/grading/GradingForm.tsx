import type { GradingFormMutation } from "@/__generated__/GradingFormMutation.graphql";
import type { GradingFormReloadQuery } from "@/__generated__/GradingFormReloadQuery.graphql";
import { toRequestError, useRequest } from "@/src/request";
import { StatusChip } from "@/components/assignment/shared/StatusChip";
import { useUnsavedGuard } from "@/components/assignment/shared/useUnsavedGuard";
import {
  Alert,
  Button,
  TextField,
  ToggleButton,
  ToggleButtonGroup,
} from "@mui/material";
import { useEffect, useState } from "react";
import toast from "react-hot-toast";
import { fetchQuery, graphql, useRelayEnvironment } from "react-relay";
import {
  hasScores,
  maxPoints,
  pointsOf,
  type SubmissionResult,
  type SubmissionTask,
} from "../model";
import type { HandIn } from "./HandInList";

type Decision = "passed" | "failed";

function savedTexts({ results }: SubmissionResult) {
  return Object.fromEntries(
    results.map(({ itemId, score }) => [itemId, String(score ?? "")]),
  );
}

/** Points per task, and whether the student has passed. */
export function GradingForm({
  courseId,
  assessmentId,
  tasks,
  handIn,
  onHasChanges,
}: {
  courseId: string;
  assessmentId: string;
  tasks: readonly SubmissionTask[];
  handIn: HandIn;
  onHasChanges: (hasChanges: boolean) => void;
}) {
  const { status } = handIn.result;
  const isPublished = status !== "pending";
  const [texts, setTexts] = useState(() => savedTexts(handIn.result));
  const [decision, setDecision] = useState<Decision | null>(
    isPublished ? (status as Decision) : null,
  );
  const [hasChanges, setHasChanges] = useState(false);
  const [error, setError] = useState<string>();

  const [save, isSaving] = useRequest<GradingFormMutation>(graphql`
    mutation GradingFormMutation($result: InputResult!) {
      updateResult(result: $result) {
        status
        results {
          itemId
          score
        }
      }
    }
  `);

  const environment = useRelayEnvironment();

  /** Shows the new files beside the form, which keeps what was entered. */
  const reloadFiles = () =>
    fetchQuery<GradingFormReloadQuery>(
      environment,
      graphql`
        query GradingFormReloadQuery($id: UUID!) {
          submissionExerciseForLecturer(assessmentId: $id) {
            ...HandInListFragment
          }
        }
      `,
      { id: assessmentId },
    )
      .toPromise()
      // the message already asks to look at the files again
      .catch(() => undefined);

  useEffect(() => onHasChanges(hasChanges), [hasChanges, onHasChanges]);
  useUnsavedGuard(hasChanges, "The points are not saved.");

  const textOf = (itemId: string) => texts[itemId] ?? "";
  const points = tasks.map(({ itemId, maxScore }) =>
    pointsOf(textOf(itemId), maxScore),
  );
  const hasInvalid = tasks.some(
    ({ itemId }, index) =>
      textOf(itemId).trim() !== "" && points[index] === undefined,
  );
  const missing = tasks.filter((_, index) => points[index] === undefined);
  const sum = points.reduce<number>((total, value) => total + (value ?? 0), 0);

  async function submit(newStatus: Decision | "pending") {
    setError(undefined);
    try {
      await save(
        {
          result: {
            // a result has the id of the hand-in it belongs to
            id: handIn.id,
            assessmentId,
            courseId,
            status: newStatus,
            // refused if the student has exchanged files in the meantime
            fileIds: handIn.files
              .filter(({ downloadUrl }) => downloadUrl)
              .map(({ id }) => id),
            // null takes back what was entered before
            results: tasks.map(({ itemId }, index) => ({
              itemId,
              score: points[index] ?? null,
            })),
          },
        },
        (store) => {
          const saved = store.getRootField("updateResult");
          const result = store.get(handIn.id)?.getLinkedRecord("result");
          if (!saved || !result) return;
          result.setValue(saved.getValue("status"), "status");
          result.setLinkedRecords(
            saved.getLinkedRecords("results") ?? [],
            "results",
          );
        },
      );
      setHasChanges(false);
      toast.success(
        newStatus !== "pending"
          ? "Result published"
          : isPublished
            ? "Result taken back"
            : "Draft saved",
      );
    } catch (cause) {
      const { message, code } = toRequestError(cause);
      if (code === "FILES_CHANGED") await reloadFiles();
      setError(message);
    }
  }

  function publish() {
    if (!decision || hasInvalid) return;
    if (missing.length > 0) {
      const names = missing.map(({ number, name }) => `${number}. ${name}`);
      setError(`Enter points for every task. Missing: ${names.join(", ")}`);
      return;
    }
    void submit(decision);
  }

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        publish();
      }}
      className="flex flex-col gap-4"
    >
      <div className="flex items-center justify-between gap-2">
        <h3 className="text-base font-medium">Grading</h3>
        <StatusChip
          status={
            isPublished
              ? status === "passed"
                ? "passed"
                : "failed"
              : hasScores(handIn.result)
                ? "draft"
                : "waiting"
          }
        />
      </div>

      {tasks.map(({ itemId, number, name, maxScore }, index) => {
        const isInvalid =
          textOf(itemId).trim() !== "" && points[index] === undefined;
        return (
          <TextField
            key={itemId}
            label={`${number}. ${name}`}
            value={textOf(itemId)}
            onChange={({ target }) => {
              setTexts((old) => ({ ...old, [itemId]: target.value }));
              setHasChanges(true);
            }}
            error={isInvalid}
            helperText={
              isInvalid
                ? `Whole points from 0 to ${maxScore}`
                : `Up to ${maxScore}`
            }
            autoComplete="off"
            fullWidth
            slotProps={{ htmlInput: { inputMode: "numeric" } }}
          />
        );
      })}

      {tasks.length > 0 && (
        <p className="flex justify-between font-medium tabular-nums">
          <span>Sum</span>
          <span>
            {sum} of {maxPoints(tasks)}
          </span>
        </p>
      )}

      <ToggleButtonGroup
        exclusive
        fullWidth
        value={decision}
        onChange={(_, value: Decision | null) => {
          if (!value) return;
          setDecision(value);
          setHasChanges(true);
        }}
        aria-label="Result"
      >
        <ToggleButton value="passed" color="success">
          Passed
        </ToggleButton>
        <ToggleButton value="failed" color="error">
          Not passed
        </ToggleButton>
      </ToggleButtonGroup>

      {error && <Alert severity="error">{error}</Alert>}

      <div className="flex flex-wrap gap-2">
        <Button
          type="submit"
          variant="contained"
          loading={isSaving}
          disabled={!decision || hasInvalid}
        >
          {isPublished ? "Save changes" : "Publish result"}
        </Button>
        <Button
          variant="outlined"
          disabled={isSaving || hasInvalid}
          onClick={() => submit("pending")}
        >
          {isPublished ? "Take back" : "Save draft"}
        </Button>
      </div>
      <p className="text-[13px] text-fg-muted">
        {isPublished
          ? "The student sees this result. Taking it back hides it and keeps it as a draft."
          : "Students see nothing until you publish. An empty field is not graded; 0 is a grade. A draft keeps the points, but not the choice of passed or not passed."}
      </p>
    </form>
  );
}
