import {
  formatDateTime,
  formatNumber,
  plural,
} from "@/components/assignment/shared/format";
import { matchesSearch } from "@/components/submissions/grading/HandInFilter";
import { EmptyState } from "@/components/ui/EmptyState";
import { ChevronRight, Refresh } from "@mui/icons-material";
import { Button, MenuItem, TextField } from "@mui/material";
import { useMemo, useState } from "react";
import { AttemptChip } from "../AttemptChip";
import {
  type Attempt,
  isPassed,
  isUnchecked,
  latestSubmitted,
  stateOf,
} from "../model";
import { GradeSolutionDialog } from "./GradeSolutionDialog";
import type { UmlExercise } from "./LecturerUmlPage";
import { useStudentNames } from "./useStudentNames";

export type StudentWork = {
  studentId: string;
  name: string;
  searchText: string;
  solutions: UmlExercise["studentSubmissions"][number]["solutions"];
};

const NOT_GRADED = ["waiting", "failed", "evaluating"];

const filters: {
  label: string;
  matches: (latest: Attempt | undefined) => boolean;
}[] = [
  { label: "All", matches: () => true },
  {
    label: "Not graded",
    matches: (latest) => NOT_GRADED.includes(stateOf(latest)),
  },
  { label: "Graded by AI, not checked", matches: isUnchecked },
];

/** All students who have started, and how their last diagram was graded. */
export function SolutionsTab({
  courseId,
  assessmentId,
  exercise,
  onReload,
}: {
  courseId: string;
  assessmentId: string;
  exercise: UmlExercise;
  onReload: () => Promise<void>;
}) {
  const { studentSubmissions } = exercise;
  const names = useStudentNames(
    studentSubmissions.map(({ studentId }) => studentId),
  );
  const [search, setSearch] = useState("");
  const [filter, setFilter] = useState(0);
  const [isReloading, setReloading] = useState(false);
  /** Order fixed on opening, so that a graded student stays in place. */
  const [opened, setOpened] = useState<{ ids: string[]; current: string }>();

  const students = useMemo(
    () =>
      studentSubmissions
        .filter(({ solutions }) => solutions.length > 0)
        .map(({ studentId, solutions }): StudentWork => ({
          studentId,
          solutions,
          name: names.get(studentId)?.name ?? "Unknown user",
          searchText: `${names.get(studentId)?.searchText ?? ""} ${studentId}`,
        }))
        .sort((a, b) => a.name.localeCompare(b.name)),
    [studentSubmissions, names],
  );
  const visible = students.filter(
    ({ solutions, searchText }) =>
      matchesSearch(search, searchText) &&
      filters[filter].matches(latestSubmitted(solutions)),
  );

  if (students.length === 0) {
    return (
      <EmptyState title="Nobody has started yet">
        Diagrams of students appear here.
      </EmptyState>
    );
  }

  const openedStudents = opened?.ids.flatMap(
    (id) => students.find(({ studentId }) => studentId === id) ?? [],
  );

  return (
    <>
      <Statistics students={students} exercise={exercise} />
      <div className="my-4 flex flex-wrap items-center gap-x-4 gap-y-2">
        <TextField
          label="Search students"
          type="search"
          size="small"
          value={search}
          onChange={(event) => setSearch(event.target.value)}
          sx={{ width: { xs: "100%", sm: 280 } }}
        />
        <TextField
          select
          label="Show"
          size="small"
          value={filter}
          onChange={({ target }) => setFilter(Number(target.value))}
          sx={{ width: { xs: "100%", sm: 280 } }}
        >
          {filters.map(({ label, matches }, index) => (
            <MenuItem key={label} value={index}>
              {label} (
              {
                students.filter(({ solutions }) =>
                  matches(latestSubmitted(solutions)),
                ).length
              }
              )
            </MenuItem>
          ))}
        </TextField>
        <Button
          startIcon={<Refresh />}
          loading={isReloading}
          onClick={async () => {
            setReloading(true);
            await onReload();
            setReloading(false);
          }}
          sx={{ ml: "auto" }}
        >
          Update
        </Button>
      </div>

      {visible.length === 0 ? (
        <EmptyState title="No student matches">
          Change the search or show all students.
        </EmptyState>
      ) : (
        <ul className="flex flex-col gap-2">
          {visible.map((student) => (
            <li key={student.studentId}>
              <StudentButton
                student={student}
                exercise={exercise}
                onClick={() =>
                  setOpened({
                    ids: visible.map(({ studentId }) => studentId),
                    current: student.studentId,
                  })
                }
              />
            </li>
          ))}
        </ul>
      )}

      {opened && openedStudents && (
        <GradeSolutionDialog
          courseId={courseId}
          assessmentId={assessmentId}
          exercise={exercise}
          students={openedStudents}
          currentId={opened.current}
          onSelect={(id) => setOpened((old) => old && { ...old, current: id })}
          onClose={() => setOpened(undefined)}
        />
      )}
    </>
  );
}

function StudentButton({
  student: { name, solutions },
  exercise,
  onClick,
}: {
  student: StudentWork;
  exercise: UmlExercise;
  onClick: () => void;
}) {
  const latest = latestSubmitted(solutions);
  const submittedCount = solutions.filter((it) => it.submittedAt).length;
  const hasDraft = submittedCount < solutions.length;
  return (
    <button
      type="button"
      onClick={onClick}
      className="flex min-h-tap w-full items-center gap-3 rounded-box border border-line-strong bg-surface py-2 pr-2 pl-4 text-left hover:bg-surface-hover"
    >
      <span className="flex min-w-0 grow flex-wrap items-center gap-x-4 gap-y-1">
        <span className="min-w-0 grow basis-52">
          <span className="block font-medium wrap-anywhere">{name}</span>
          <span className="block text-[13px] text-fg-muted">
            {latest?.submittedAt
              ? `${plural(submittedCount, "attempt")}, last ${formatDateTime(latest.submittedAt)}`
              : "Nothing submitted"}
            {latest && hasDraft && ", working on another one"}
          </span>
        </span>
        <span className="flex items-center gap-3">
          {latest?.feedback && (
            <span className="text-sm whitespace-nowrap text-fg-muted tabular-nums">
              {latest.feedback.points} of {exercise.totalPoints}
            </span>
          )}
          <AttemptChip attempt={latest ?? solutions[0]} scoring={exercise} />
        </span>
      </span>
      <ChevronRight color="action" />
    </button>
  );
}

function Statistics({
  students,
  exercise,
}: {
  students: readonly StudentWork[];
  exercise: UmlExercise;
}) {
  const latest = students.map(({ solutions }) => latestSubmitted(solutions));
  const points = latest.flatMap((solution) =>
    stateOf(solution) === "graded" && !solution!.feedback!.provisional
      ? [solution!.feedback!.points]
      : [],
  );
  const passed = points.filter((value) => isPassed(value, exercise)).length;
  const average = points.reduce((sum, value) => sum + value, 0) / points.length;

  const facts: [string, string | number][] = [
    ["Students", students.length],
    ["Passed", passed],
    ["Not passed", points.length - passed],
    [
      latest.some((solution) => solution?.feedback?.provisional)
        ? "Not graded or confirmed"
        : "Not graded",
      latest.filter(Boolean).length - points.length,
    ],
    [
      "Working on it",
      students.filter(({ solutions }) =>
        solutions.some(({ submittedAt }) => !submittedAt),
      ).length,
    ],
    [
      "Average points",
      points.length > 0
        ? `${formatNumber(average)} of ${exercise.totalPoints}`
        : "–",
    ],
  ];
  return (
    <dl className="grid grid-cols-2 gap-3 rounded-card bg-surface-muted p-4 sm:grid-cols-3 lg:grid-cols-6">
      {facts.map(([label, value]) => (
        <div key={label}>
          <dt className="text-[13px] text-fg-muted">{label}</dt>
          <dd className="text-[19px]/6 font-medium tabular-nums">{value}</dd>
        </div>
      ))}
    </dl>
  );
}
