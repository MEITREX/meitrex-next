import { formatDate } from "./shared/format";

const typeNames: Record<string, string> = {
  EXERCISE_SHEET: "Exercise sheet",
  PHYSICAL_TEST: "Test on paper",
};

/** The kind as a title. */
export function typeName(assignmentType: string) {
  return typeNames[assignmentType] ?? "Exercise";
}

/** The kind within a sentence. */
export function typeWord(assignmentType: string) {
  return assignmentType === "PHYSICAL_TEST" ? "test" : "exercise sheet";
}

/** For example "Exercise sheet, due 19 Jan 2027". */
export function assignmentSubtitle({
  assignmentType,
  date,
}: {
  assignmentType: string;
  date?: string | null;
}) {
  const name = typeName(assignmentType);
  if (!date) return name;
  return assignmentType === "EXERCISE_SHEET"
    ? `${name}, due ${formatDate(date)}`
    : `${name}, ${formatDate(date)}`;
}

/** Shown as text: the description is not HTML. */
export function AssignmentDescription({ text }: { text?: string | null }) {
  return text ? (
    <p className="mb-4 max-w-prose whitespace-pre-line wrap-anywhere">{text}</p>
  ) : null;
}

/** What the date of an assignment means. */
export function dateLabel(assignmentType: string) {
  return assignmentType === "PHYSICAL_TEST" ? "Date of the test" : "Due date";
}
