import { type ClipboardEvent, type KeyboardEvent, useRef } from "react";
import { GradingRow } from "./GradingRow";
import { formatCredits } from "./model";
import type { GradingTableState } from "./useGradingTable";
import type { Student } from "./useStudents";

type CellPosition = { input: HTMLInputElement; row: number; column: number };

/** Students by exercises, to be filled in with the keyboard. */
export function GradingTable({
  table,
  students,
  totalCredits,
}: {
  table: GradingTableState;
  /** The rows to show, after filtering. */
  students: readonly Student[];
  totalCredits: number;
}) {
  const boxRef = useRef<HTMLDivElement>(null);
  const { groups, columns, required, saved, edits } = table;
  const hasSubexercises = groups.some(({ columns: parts }) => parts.length > 1);

  function positionOf(target: EventTarget): CellPosition | null {
    if (!(target instanceof HTMLInputElement)) return null;
    const { student, column } = target.dataset;
    const row = students.findIndex(({ id }) => id === student);
    return row < 0 ? null : { input: target, row, column: Number(column) };
  }

  function focusCell(row: number, column: number) {
    const student = students[row];
    if (!student || !columns[column]) return;
    const input = boxRef.current?.querySelector<HTMLInputElement>(
      `input[data-student="${student.id}"][data-column="${column}"]`,
    );
    input?.focus();
    input?.select();
  }

  function onKeyDown(event: KeyboardEvent) {
    const cell = positionOf(event.target);
    if (!cell || event.ctrlKey || event.metaKey || event.altKey) return;
    const { input, row, column } = cell;
    const isAllSelected =
      input.selectionStart === 0 && input.selectionEnd === input.value.length;
    const isAtStart = input.selectionEnd === 0 || isAllSelected;
    const isAtEnd = input.selectionStart === input.value.length;

    switch (event.key) {
      case "Enter":
        focusCell(row + (event.shiftKey ? -1 : 1), column);
        break;
      case "ArrowDown":
        focusCell(row + 1, column);
        break;
      case "ArrowUp":
        focusCell(row - 1, column);
        break;
      case "ArrowLeft":
        if (event.shiftKey || !isAtStart) return;
        focusCell(row, column - 1);
        break;
      case "ArrowRight":
        if (event.shiftKey || !(isAtEnd || isAllSelected)) return;
        focusCell(row, column + 1);
        break;
      case "Escape":
        table.edit(students[row].id, columns[column].id, undefined);
        break;
      default:
        return;
    }
    event.preventDefault();
  }

  function onPaste(event: ClipboardEvent) {
    const cell = positionOf(event.target);
    if (!cell) return;
    const isBlock = table.paste(
      event.clipboardData.getData("text/plain"),
      students.map(({ id }) => id),
      cell,
    );
    if (isBlock) event.preventDefault();
  }

  const headCell =
    "sticky z-20 border-b border-line-strong bg-surface-muted px-3 py-2 text-[13px]/4 font-medium whitespace-nowrap";

  return (
    <div
      ref={boxRef}
      className="thin-scrollbar max-h-[70dvh] scroll-pt-24 scroll-pl-56 overflow-auto rounded-card border border-line-strong"
      onKeyDown={onKeyDown}
      onPaste={onPaste}
      onFocus={(event) => {
        if (event.target instanceof HTMLInputElement) event.target.select();
      }}
    >
      <table className="w-full border-separate border-spacing-0">
        <thead>
          <tr>
            <th
              scope="col"
              rowSpan={hasSubexercises ? 2 : 1}
              className={`${headCell} top-0 left-0 z-30 border-r text-left`}
            >
              Student
            </th>
            {groups.map(({ id, label, columns: parts }) => (
              <th
                key={id}
                scope={parts.length > 1 ? "colgroup" : "col"}
                colSpan={parts.length}
                rowSpan={hasSubexercises && parts.length === 1 ? 2 : 1}
                className={`${headCell} top-0 ${parts.length > 1 ? "h-9 text-center" : "text-right"}`}
              >
                {parts.length > 1 ? (
                  label
                ) : (
                  <ColumnTitle label={label} max={parts[0].max} />
                )}
              </th>
            ))}
            <th
              scope="col"
              rowSpan={hasSubexercises ? 2 : 1}
              className={`${headCell} top-0 text-right`}
            >
              <ColumnTitle label="Sum" max={totalCredits} />
            </th>
            <th
              scope="col"
              rowSpan={hasSubexercises ? 2 : 1}
              className={`${headCell} top-0 text-left`}
            >
              Result
              <span className="block font-normal text-fg-muted">
                from {formatCredits(required)}
              </span>
            </th>
          </tr>
          {hasSubexercises && (
            <tr>
              {groups
                .filter(({ columns: parts }) => parts.length > 1)
                .flatMap(({ columns: parts }) => parts)
                .map(({ id, label, max }) => (
                  <th
                    key={id}
                    scope="col"
                    className={`${headCell} top-9 text-right`}
                  >
                    <ColumnTitle label={label} max={max} />
                  </th>
                ))}
            </tr>
          )}
        </thead>
        <tbody>
          {students.map((student) => (
            <GradingRow
              key={student.id}
              student={student}
              columns={columns}
              required={required}
              saved={saved[student.id]}
              edits={edits[student.id]}
              onEdit={table.edit}
              onSettle={table.settle}
            />
          ))}
        </tbody>
      </table>
    </div>
  );
}

function ColumnTitle({ label, max }: { label: string; max: number }) {
  return (
    <>
      {label}
      <span className="block font-normal text-fg-muted">
        of {formatCredits(max)}
      </span>
    </>
  );
}
