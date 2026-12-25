/*
 * The grading table without any React: columns, what the tutor typed, and how
 * both become input for `saveGradings`. An empty cell means "not graded",
 * which is something else than 0 credits.
 */

export type GradedPart = {
  itemId: string;
  number?: string | null;
};

export type GradedExercise = GradedPart & {
  totalExerciseCredits: number;
  subexercises: readonly (GradedPart & { totalSubexerciseCredits: number })[];
};

export type GradedAssignment = {
  totalCredits?: number | null;
  requiredPercentage?: number | null;
  exercises?: readonly GradedExercise[] | null;
};

export type StoredGrading = {
  studentId: string;
  achievedCredits?: number | null;
  exerciseGradings?:
    | readonly {
        itemId: string;
        achievedCredits: number;
        subexerciseGradings: readonly (
          | {
              itemId: string;
              achievedCredits: number;
            }
          | null
          | undefined
        )[];
      }[]
    | null;
};

/** One cell a tutor can fill in: a subexercise, or an exercise without any. */
export type Column = {
  id: string;
  label: string;
  max: number;
};

export type ColumnGroup = { id: string; label: string; columns: Column[] };

/** Stands for the whole assignment if it has no exercises. */
export const WHOLE_ASSIGNMENT = "whole-assignment";

export type Row<T> = Readonly<Record<string, T>>;
/** Rows by student, cells by column. A missing cell is not graded. */
export type Table<T> = Readonly<Record<string, Row<T>>>;

export type GradingInput = {
  studentId: string;
  achievedCredits?: number | null;
  items: { itemId: string; achievedCredits: number | null }[];
};

// --- columns ---

export function exerciseLabel(part: Pick<GradedPart, "number">, index: number) {
  return part.number?.trim() || String(index + 1);
}

/** "2b", no matter whether the lecturer named the part "b" or "2b". */
export function subexerciseLabel(
  exercise: string,
  part: Pick<GradedPart, "number">,
  index: number,
) {
  const own = part.number?.trim() || String.fromCharCode(97 + (index % 26));
  return own.startsWith(exercise) ? own : exercise + own;
}

export function columnGroups(assignment: GradedAssignment): ColumnGroup[] {
  const exercises = assignment.exercises ?? [];
  if (exercises.length === 0) {
    const column = {
      id: WHOLE_ASSIGNMENT,
      label: "Points",
      max: assignment.totalCredits ?? 0,
    };
    return [{ id: column.id, label: column.label, columns: [column] }];
  }
  return exercises.map((exercise, index) => {
    const label = exerciseLabel(exercise, index);
    return {
      id: exercise.itemId,
      label,
      columns: exercise.subexercises.length
        ? exercise.subexercises.map((part, partIndex) => ({
            id: part.itemId,
            label: subexerciseLabel(label, part, partIndex),
            max: part.totalSubexerciseCredits,
          }))
        : [{ id: exercise.itemId, label, max: exercise.totalExerciseCredits }],
    };
  });
}

// --- cells ---

export type Parsed = { credits: number | null; problem?: string };

/** Reads a cell; accepts decimal comma and decimal point. */
export function parseCredits(text: string, max: number): Parsed {
  const trimmed = text.trim();
  if (trimmed === "") return { credits: null };
  if (/^-\s*\d/.test(trimmed)) {
    return { credits: null, problem: "Points can't be negative" };
  }
  if (!/^(\d+([.,]\d*)?|[.,]\d+)$/.test(trimmed)) {
    return { credits: null, problem: `"${trimmed}" is not a number` };
  }
  const credits = Number(trimmed.replace(",", "."));
  return credits > max
    ? { credits: null, problem: `At most ${formatCredits(max)} points` }
    : { credits };
}

/** Without the noise of adding up fractions. */
export function formatCredits(credits: number) {
  return String(Math.round(credits * 10_000) / 10_000);
}

export function creditsText(credits: number) {
  return `${formatCredits(credits)} ${credits === 1 ? "point" : "points"}`;
}

export function cellText(
  saved: Row<number> | undefined,
  edits: Row<string> | undefined,
  columnId: string,
) {
  const stored = saved?.[columnId];
  return (
    edits?.[columnId] ?? (stored === undefined ? "" : formatCredits(stored))
  );
}

export function storedCredits(gradings: readonly StoredGrading[]) {
  const table: Record<string, Row<number>> = {};
  for (const grading of gradings) {
    const row: Record<string, number> = {};
    for (const exercise of grading.exerciseGradings ?? []) {
      row[exercise.itemId] = exercise.achievedCredits;
      for (const part of exercise.subexerciseGradings) {
        if (part) row[part.itemId] = part.achievedCredits;
      }
    }
    if (grading.achievedCredits != null) {
      row[WHOLE_ASSIGNMENT] = grading.achievedCredits;
    }
    table[grading.studentId] = row;
  }
  return table;
}

/** Returns the same table if nothing changes, so that rows need no update. */
export function setCell(
  edits: Table<string>,
  studentId: string,
  columnId: string,
  /** Undefined goes back to what is saved. */
  text: string | undefined,
): Table<string> {
  const row = edits[studentId] ?? {};
  if (row[columnId] === text) return edits;
  const next = { ...row };
  if (text === undefined) delete next[columnId];
  else next[columnId] = text;
  if (Object.keys(next).length > 0) return { ...edits, [studentId]: next };
  const rest = { ...edits };
  delete rest[studentId];
  return rest;
}

// --- changes ---

export type Change = {
  studentId: string;
  columnId: string;
  credits: number | null;
};

/** Cells that differ from what is saved, and cells that can't be saved. */
export function changesOf(
  columns: readonly Column[],
  saved: Table<number>,
  edits: Table<string>,
) {
  const changes: Change[] = [];
  const invalid: { studentId: string; columnId: string; problem: string }[] =
    [];
  for (const [studentId, row] of Object.entries(edits)) {
    for (const { id: columnId, max } of columns) {
      const text = row[columnId];
      if (text === undefined) continue;
      const { credits, problem } = parseCredits(text, max);
      if (problem) invalid.push({ studentId, columnId, problem });
      else if (credits !== (saved[studentId]?.[columnId] ?? null)) {
        changes.push({ studentId, columnId, credits });
      }
    }
  }
  return { changes, invalid };
}

/** One entry per student; the server takes at most `size` in one call. */
export function toCalls(changes: readonly Change[], size: number) {
  const byStudent = new Map<string, GradingInput>();
  for (const { studentId, columnId, credits } of changes) {
    const input = byStudent.get(studentId) ?? { studentId, items: [] };
    if (columnId === WHOLE_ASSIGNMENT) input.achievedCredits = credits;
    else input.items.push({ itemId: columnId, achievedCredits: credits });
    byStudent.set(studentId, input);
  }
  const inputs = [...byStudent.values()];
  const calls: GradingInput[][] = [];
  for (let start = 0; start < inputs.length; start += size) {
    calls.push(inputs.slice(start, start + size));
  }
  return calls;
}

/** Forgets what was typed where it has arrived, but not what changed since. */
export function withoutSaved(
  edits: Table<string>,
  columns: readonly Column[],
  sent: readonly GradingInput[],
) {
  const maxima = new Map(columns.map(({ id, max }) => [id, max]));
  let next = edits;
  for (const { studentId, achievedCredits, items } of sent) {
    const cells = [
      ...items,
      ...(achievedCredits === undefined
        ? []
        : [{ itemId: WHOLE_ASSIGNMENT, achievedCredits }]),
    ];
    for (const { itemId, achievedCredits: credits } of cells) {
      const text = next[studentId]?.[itemId];
      if (text === undefined) continue;
      const now = parseCredits(text, maxima.get(itemId) ?? 0);
      if (!now.problem && now.credits === credits) {
        next = setCell(next, studentId, itemId, undefined);
      }
    }
  }
  return next;
}

// --- rows ---

export type RowSummary = {
  graded: number;
  /** Of everything graded so far. */
  sum: number;
  hasProblem: boolean;
  status: "passed" | "failed" | "incomplete" | "ungraded";
};

const DEFAULT_REQUIRED_SHARE = 0.5;

export function requiredCredits(assignment: GradedAssignment) {
  return (
    (assignment.requiredPercentage ?? DEFAULT_REQUIRED_SHARE) *
    (assignment.totalCredits ?? 0)
  );
}

export function summarize(
  columns: readonly Column[],
  required: number,
  saved: Row<number> | undefined,
  edits: Row<string> | undefined,
): RowSummary {
  let graded = 0;
  let sum = 0;
  let hasProblem = false;
  for (const { id, max } of columns) {
    const text = edits?.[id];
    // stored credits may be above a maximum that was lowered since
    const { credits, problem } =
      text === undefined
        ? { credits: saved?.[id] ?? null, problem: undefined }
        : parseCredits(text, max);
    if (problem) hasProblem = true;
    if (credits !== null) {
      graded++;
      sum += credits;
    }
  }
  sum = Math.round(sum * 10_000) / 10_000;
  const status =
    graded === 0 && !hasProblem
      ? "ungraded"
      : graded < columns.length
        ? "incomplete"
        : sum + 1e-6 >= required
          ? "passed"
          : "failed";
  return { graded, sum, hasProblem, status };
}

// --- clipboard ---

/** Cells copied from a spreadsheet: tabs between columns, one line per row. */
export function parseClipboard(text: string) {
  return text
    .replace(/(\r?\n)+$/, "")
    .split(/\r?\n/)
    .map((line) => line.split("\t").map((cell) => cell.trim()));
}

/**
 * Writes a block into the table, from one cell to the right and down. Empty
 * cells of the block are skipped: they must not delete credits unnoticed.
 */
export function pasteBlock(
  edits: Table<string>,
  block: readonly (readonly string[])[],
  studentIds: readonly string[],
  columnIds: readonly string[],
  start: { row: number; column: number },
) {
  let next = edits;
  let filled = 0;
  let empty = 0;
  let outside = 0;
  block.forEach((cells, rowOffset) =>
    cells.forEach((text, columnOffset) => {
      const studentId = studentIds[start.row + rowOffset];
      const columnId = columnIds[start.column + columnOffset];
      if (text === "") empty++;
      else if (studentId === undefined || columnId === undefined) outside++;
      else {
        next = setCell(next, studentId, columnId, text);
        filled++;
      }
    }),
  );
  return { edits: next, filled, empty, outside };
}
