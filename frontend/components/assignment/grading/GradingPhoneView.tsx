import { ChevronLeft, ChevronRight } from "@mui/icons-material";
import { Button, TextField } from "@mui/material";
import { type KeyboardEvent, useRef } from "react";
import { formatCredits, parseCredits } from "./model";
import { ResultChip } from "./ResultChip";
import type { GradingTableState } from "./useGradingTable";
import type { Student } from "./useStudents";

/** The grading table on phones: a list, and one student at a time. */
export function GradingPhoneView({
  table,
  students,
  totalCredits,
  openId,
  onOpen,
}: {
  table: GradingTableState;
  students: readonly Student[];
  totalCredits: number;
  openId: string | undefined;
  onOpen: (studentId: string | undefined) => void;
}) {
  const index = students.findIndex(({ id }) => id === openId);
  if (index >= 0) {
    return (
      <StudentForm
        key={students[index].id}
        table={table}
        student={students[index]}
        position={`${index + 1} of ${students.length}`}
        totalCredits={totalCredits}
        previous={students[index - 1]}
        next={students[index + 1]}
        onOpen={onOpen}
      />
    );
  }

  return (
    <ul className="flex flex-col gap-2">
      {students.map((student) => (
        <li key={student.id}>
          <button
            type="button"
            onClick={() => onOpen(student.id)}
            className="flex min-h-tap w-full items-center gap-3 rounded-box border border-line-strong bg-surface px-4 py-3 text-left hover:bg-surface-hover"
          >
            <span className="min-w-0 grow">
              <span className="block truncate font-medium">{student.name}</span>
              <span className="block truncate text-[13px] text-fg-muted">
                {student.userName}
              </span>
            </span>
            <ResultChip
              summary={table.summaryOf(student.id)}
              columnCount={table.columns.length}
            />
            <ChevronRight className="text-fg-muted" />
          </button>
        </li>
      ))}
    </ul>
  );
}

function StudentForm({
  table,
  student,
  position,
  totalCredits,
  previous,
  next,
  onOpen,
}: {
  table: GradingTableState;
  student: Student;
  position: string;
  totalCredits: number;
  previous: Student | undefined;
  next: Student | undefined;
  onOpen: (studentId: string | undefined) => void;
}) {
  const formRef = useRef<HTMLDivElement>(null);
  const summary = table.summaryOf(student.id);

  /** Enter goes on to the next field, and from the last one to the buttons. */
  function onKeyDown(event: KeyboardEvent) {
    if (event.key !== "Enter" || !(event.target instanceof HTMLInputElement)) {
      return;
    }
    event.preventDefault();
    const inputs = [...(formRef.current?.querySelectorAll("input") ?? [])];
    const following = inputs[inputs.indexOf(event.target) + 1];
    if (following) following.focus();
    else event.target.blur();
  }

  return (
    <div>
      <div className="flex flex-wrap items-center gap-2">
        <Button startIcon={<ChevronLeft />} onClick={() => onOpen(undefined)}>
          All students
        </Button>
        <span className="ml-auto text-sm text-fg-muted">{position}</span>
      </div>
      <h2 className="mt-2 text-[19px]/6 font-medium wrap-anywhere">
        {student.name}
      </h2>
      <p className="text-sm text-fg-muted wrap-anywhere">{student.userName}</p>

      <div
        ref={formRef}
        onKeyDown={onKeyDown}
        className="mt-4 grid grid-cols-1 gap-4 sm:grid-cols-2"
      >
        {table.columns.map(({ id, label, max }) => {
          const text = table.textOf(student.id, id);
          const { problem } = parseCredits(text, max);
          return (
            <TextField
              key={id}
              label={
                table.columns.length === 1 && label === "Points"
                  ? label
                  : `Exercise ${label}`
              }
              value={text}
              placeholder="Not graded"
              error={problem !== undefined}
              helperText={problem ?? `of ${formatCredits(max)}`}
              onChange={(event) =>
                table.edit(student.id, id, event.target.value)
              }
              onBlur={() => table.settle(student.id, id)}
              fullWidth
              slotProps={{
                htmlInput: { inputMode: "decimal", enterKeyHint: "next" },
                inputLabel: { shrink: true },
              }}
            />
          );
        })}
      </div>

      <div className="mt-4 flex flex-wrap items-center justify-between gap-2 rounded-card bg-surface-muted px-4 py-3">
        <span>
          Sum:{" "}
          <strong className="font-medium tabular-nums">
            {summary.graded > 0 ? formatCredits(summary.sum) : "–"} of{" "}
            {formatCredits(totalCredits)}
          </strong>
        </span>
        <ResultChip summary={summary} columnCount={table.columns.length} />
      </div>

      <div className="mt-4 grid grid-cols-2 gap-2">
        <Button
          variant="outlined"
          startIcon={<ChevronLeft />}
          disabled={!previous}
          onClick={() => onOpen(previous?.id)}
        >
          Previous
        </Button>
        <Button
          variant="outlined"
          endIcon={<ChevronRight />}
          disabled={!next}
          onClick={() => onOpen(next?.id)}
        >
          Next
        </Button>
      </div>
    </div>
  );
}
