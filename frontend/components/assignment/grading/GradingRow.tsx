import { WarningAmberOutlined } from "@mui/icons-material";
import { memo } from "react";
import {
  cellText,
  type Column,
  formatCredits,
  parseCredits,
  type Row,
  type RowSummary,
  summarize,
} from "./model";
import { ResultChip } from "./ResultChip";
import type { Student } from "./useStudents";

/** One student in the table. Only a change of its own cells updates it. */
export const GradingRow = memo(function GradingRow({
  student,
  columns,
  required,
  saved,
  edits,
  onEdit,
  onSettle,
}: {
  student: Student;
  columns: readonly Column[];
  required: number;
  saved: Row<number> | undefined;
  edits: Row<string> | undefined;
  onEdit: (studentId: string, columnId: string, text: string) => void;
  onSettle: (studentId: string, columnId: string) => void;
}) {
  const summary = summarize(columns, required, saved, edits);

  return (
    <tr className="group">
      <th
        scope="row"
        className="sticky left-0 z-10 max-w-56 min-w-40 border-r border-b border-line-strong bg-surface px-3 py-1 text-left font-normal group-focus-within:bg-surface-muted"
      >
        <span className="block truncate font-medium" title={student.name}>
          {student.name}
        </span>
        <span className="block truncate text-[13px]/4 text-fg-muted">
          {student.userName}
        </span>
      </th>
      {columns.map((column, index) => (
        <Cell
          key={column.id}
          studentId={student.id}
          studentName={student.name}
          column={column}
          columnIndex={index}
          saved={saved}
          edits={edits}
          onEdit={onEdit}
          onSettle={onSettle}
        />
      ))}
      <SumCell summary={summary} />
      <td className="border-b border-line px-3 py-1">
        <ResultChip summary={summary} columnCount={columns.length} />
      </td>
    </tr>
  );
});

function SumCell({ summary }: { summary: RowSummary }) {
  return (
    <td className="border-b border-line px-3 py-1 text-right font-medium whitespace-nowrap tabular-nums">
      {summary.graded > 0 ? formatCredits(summary.sum) : "–"}
    </td>
  );
}

function Cell({
  studentId,
  studentName,
  column,
  columnIndex,
  saved,
  edits,
  onEdit,
  onSettle,
}: {
  studentId: string;
  studentName: string;
  column: Column;
  columnIndex: number;
  saved: Row<number> | undefined;
  edits: Row<string> | undefined;
  onEdit: (studentId: string, columnId: string, text: string) => void;
  onSettle: (studentId: string, columnId: string) => void;
}) {
  const text = cellText(saved, edits, column.id);
  const { credits, problem } = parseCredits(text, column.max);
  const isChanged =
    edits?.[column.id] !== undefined &&
    (problem !== undefined || credits !== (saved?.[column.id] ?? null));
  const look = problem
    ? "border-error bg-error-soft pl-6"
    : isChanged
      ? "border-dashed border-primary bg-primary-soft"
      : "border-line bg-surface hover:border-line-control";

  return (
    <td className="relative border-b border-line p-1">
      {problem && (
        <WarningAmberOutlined
          aria-hidden
          color="error"
          sx={{ fontSize: 16 }}
          className="pointer-events-none absolute top-1/2 left-2 -translate-y-1/2"
        />
      )}
      <input
        type="text"
        inputMode="decimal"
        autoComplete="off"
        value={text}
        placeholder="–"
        aria-label={`${studentName}, ${column.label}, at most ${formatCredits(column.max)}`}
        aria-invalid={problem !== undefined}
        title={problem}
        data-student={studentId}
        data-column={columnIndex}
        onChange={(event) => onEdit(studentId, column.id, event.target.value)}
        onBlur={() => onSettle(studentId, column.id)}
        className={`h-9 w-full min-w-16 rounded-lg border px-2 text-right tabular-nums placeholder:text-fg-subtle focus:outline-3 focus:outline-focus ${look}`}
      />
    </td>
  );
}
