import { useConfirmation } from "@/src/useConfirmation";
import { Alert, Button } from "@mui/material";
import { plural } from "../shared/format";
import type { GradingTableState } from "./useGradingTable";
import type { Student } from "./useStudents";

/** Stays at the bottom while something is not saved, and says what failed. */
export function SaveBar({
  table,
  students,
  openStudentId,
  onReload,
}: {
  table: GradingTableState;
  /** All students, to name them in messages. */
  students: readonly Student[];
  /** On phones, where the mistakes of one student are at the fields. */
  openStudentId?: string;
  onReload: () => void;
}) {
  const confirm = useConfirmation();
  const { changes, invalid, isSaving, failure, pasted } = table;
  if (!changes.length && !invalid.length && !failure && !pasted) return null;

  const nameOf = (id: string) =>
    students.find((student) => student.id === id)?.name ??
    table.columns.find((column) => column.id === id)?.label ??
    "(no longer exists)";
  const firstInvalid = invalid[0];
  const columnLabel = table.columns.find(
    ({ id }) => id === firstInvalid?.columnId,
  )?.label;

  async function discard() {
    const isSure = await confirm({
      title: "Discard changes?",
      message: `What you typed in ${plural(changes.length + invalid.length, "cell")} is lost. Saved points stay.`,
      confirmText: "Discard",
      severity: "error",
    });
    if (isSure) table.discard();
  }

  return (
    <div className="sticky bottom-2 z-40 mt-4 flex flex-col gap-3 rounded-card border border-line-strong bg-surface p-3 shadow-float">
      {failure && (
        <Alert
          severity="error"
          action={
            <Button color="inherit" onClick={onReload}>
              Reload points
            </Button>
          }
        >
          {failure.savedStudents > 0
            ? `Only ${failure.savedStudents} of ${plural(failure.allStudents, "student")} were saved. `
            : "Nothing was saved. "}
          {withNames(failure.message, nameOf)} What you typed is still here.
        </Alert>
      )}
      {firstInvalid && firstInvalid.studentId !== openStudentId && (
        <Alert severity="warning">
          {nameOf(firstInvalid.studentId)}, {columnLabel}:{" "}
          {firstInvalid.problem}.
          {invalid.length > 1 && ` ${invalid.length - 1} more like this.`} These
          cells are not saved until you correct them.
        </Alert>
      )}
      {pasted && (
        <Alert
          severity="info"
          action={
            <Button color="inherit" onClick={table.undoPaste}>
              Undo
            </Button>
          }
        >
          {pasted.message}
        </Alert>
      )}
      <div className="flex flex-wrap items-center justify-end gap-2">
        <span role="status" className="mr-auto pl-1 text-fg-muted">
          {isSaving
            ? "Saving…"
            : changes.length > 0
              ? `${plural(changes.length, "change")} not saved`
              : "Nothing to save"}
        </span>
        <Button
          disabled={isSaving || changes.length + invalid.length === 0}
          onClick={discard}
        >
          Discard
        </Button>
        <Button
          variant="contained"
          loading={isSaving}
          disabled={changes.length === 0}
          onClick={table.saveAll}
        >
          Save
        </Button>
      </div>
    </div>
  );
}

/** The server names students and exercises by their id only. */
function withNames(message: string, nameOf: (id: string) => string) {
  return message.replace(/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}/gi, (id) =>
    nameOf(id.toLowerCase()),
  );
}
