import type { StudentTableFragment$key } from "@/__generated__/StudentTableFragment.graphql";
import type { StudentTableMembersQuery } from "@/__generated__/StudentTableMembersQuery.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { useIsWide } from "@/src/useIsWide";
import { ChevronRight } from "@mui/icons-material";
import { Alert, Button, TextField } from "@mui/material";
import { useState } from "react";
import { graphql, useFragment, useLazyLoadQuery } from "react-relay";
import { BuildState } from "../build/BuildState";
import { reachable } from "../build/points";
import { SuspicionMark, TamperNote } from "../build/Suspicions";
import { formatDate, formatNumber, plural } from "../format";
import { ReleaseNotice } from "./ReleaseNotice";
import { StudentDialog } from "./StudentDialog";
import { useUserNames } from "./useUserNames";

/** Everybody who started the exercise: state, points, due date. */
export function StudentTable({
  _exercise,
  courseId,
  isAdmin,
  onChange,
}: {
  _exercise: StudentTableFragment$key;
  courseId: string;
  isAdmin: boolean;
  onChange: () => Promise<void>;
}) {
  const exercise = useFragment(
    graphql`
      fragment StudentTableFragment on ProgrammingExercise {
        totalCredits
        dueDate
        hiddenTestCount
        setup {
          hiddenTests
          testCases {
            id
            active
            heldBack
            visibility
          }
          participations {
            id
            userId
            dueDate
            submissionCount
            counted {
              id
              pushedAt
              build {
                submissionId
                state
              }
              result {
                buildFailed
                credits
                maxCredits
                unreleasedTests
                suspicions
              }
            }
            submissions(first: 1) {
              id
              build {
                submissionId
                ...BuildStateFragment
              }
            }
            ...StudentDialogFragment
          }
        }
        ...StudentDialogExerciseFragment
      }
    `,
    _exercise,
  );
  const { coursesByIds } = useLazyLoadQuery<StudentTableMembersQuery>(
    graphql`
      query StudentTableMembersQuery($courseId: UUID!) {
        coursesByIds(ids: [$courseId]) {
          id
          memberships {
            userId
            role
          }
        }
      }
    `,
    { courseId },
  );
  const isWide = useIsWide();
  const [search, setSearch] = useState("");
  const [showsSuspicious, setShowsSuspicious] = useState(false);
  const [openId, setOpenId] = useState<string | null>(null);

  const participations = exercise.setup!.participations;
  const started = new Set(participations.map(({ userId }) => userId));
  const notStarted = (coursesByIds[0]?.memberships ?? [])
    .filter(({ role, userId }) => role === "STUDENT" && !started.has(userId))
    .map(({ userId }) => userId);
  const names = useUserNames([...started, ...notStarted]);
  const nameOf = (id: string) => names.get(id) ?? "Unknown member";
  const notStartedNames = notStarted
    .flatMap((id) => names.get(id) ?? [])
    .sort((a, b) => a.localeCompare(b));
  const unnamed = notStarted.length - notStartedNames.length;

  // The number is 0 from the release on, while the tests stay as they are.
  const isReleased =
    exercise.hiddenTestCount === 0 &&
    exercise.setup!.testCases.some(
      (test) => test.active && test.visibility === "AFTER_DUE_DATE",
    );
  const suspicious = participations.filter(isSuspicious).length;
  const showsOnlySuspicious = showsSuspicious && suspicious > 0;
  const rows = participations
    .map((participation) => ({
      ...participation,
      name: nameOf(participation.userId),
    }))
    .filter(
      (row) =>
        row.name.toLowerCase().includes(search.trim().toLowerCase()) &&
        (!showsOnlySuspicious || isSuspicious(row)),
    )
    .sort((a, b) => a.name.localeCompare(b.name));
  const open = participations.find(({ id }) => id === openId);

  if (participations.length === 0) {
    return (
      <EmptyState title="No student has started yet">
        {notStarted.length > 0 &&
          `The course has ${plural(notStarted.length, "student")}.`}
      </EmptyState>
    );
  }
  return (
    <div className="flex flex-col gap-4">
      <ReleaseNotice
        participations={participations}
        setup={exercise.setup!}
        dueDate={exercise.dueDate}
      />
      {suspicious > 0 && (
        <Alert
          severity="warning"
          role="note"
          // below the text on phones
          sx={{ "& .MuiAlert-message": { flexGrow: 1 } }}
        >
          <div className="flex flex-wrap items-center justify-between gap-x-4">
            <span>
              {plural(suspicious, "result")} may be manipulated. Look at the
              code of {suspicious === 1 ? "this student" : "these students"}.
            </span>
            <Button
              color="inherit"
              size="small"
              sx={{ mx: -1, my: { md: -0.75 } }}
              onClick={() => setShowsSuspicious(!showsOnlySuspicious)}
            >
              {showsOnlySuspicious ? "Show all" : "Show only these"}
            </Button>
          </div>
        </Alert>
      )}
      <TamperNote />
      <TextField
        type="search"
        size="small"
        label="Search by name"
        value={search}
        onChange={(event) => setSearch(event.target.value)}
        sx={{ maxWidth: 360 }}
        fullWidth
      />

      {rows.length === 0 ? (
        <p className="text-fg-muted">Nobody matches.</p>
      ) : isWide ? (
        <table className="w-full text-left">
          <thead className="border-b border-line-strong text-sm text-fg-muted">
            <tr>
              {[
                "Student",
                "Newest build",
                "Hand-ins",
                "Points",
                "Due date",
              ].map((title) => (
                <th
                  key={title}
                  scope="col"
                  className="px-3 py-2 font-normal first:pl-0"
                >
                  {title}
                </th>
              ))}
              <th scope="col">
                <span className="sr-only">Details</span>
              </th>
            </tr>
          </thead>
          {rows.map((row) => (
            <tbody
              key={row.id}
              className="border-b border-line last:border-b-0 hover:bg-surface-hover"
            >
              <tr>
                <th
                  scope="row"
                  className="py-2 pr-3 pl-0 font-medium wrap-anywhere"
                >
                  {row.name}
                </th>
                <td className="px-3 py-2">
                  <NewestBuild row={row} />
                </td>
                <td className="px-3 py-2">{row.submissionCount}</td>
                <td className="px-3 py-2">
                  {row.counted?.result ? (
                    <>
                      <Points
                        result={row.counted.result}
                        totalCredits={exercise.totalCredits}
                      />
                      <span className="block text-sm text-fg-muted">
                        from {formatDate(row.counted.pushedAt)}
                      </span>
                    </>
                  ) : (
                    <span className="text-fg-muted">None yet</span>
                  )}
                </td>
                <td className="px-3 py-2">
                  <DueDate row={row} exerciseDueDate={exercise.dueDate} />
                </td>
                <td className="text-right">
                  <Button
                    size="small"
                    aria-label={`Details of ${row.name}`}
                    onClick={() => setOpenId(row.id)}
                  >
                    Details
                  </Button>
                </td>
              </tr>
              {isSuspicious(row) && (
                <tr>
                  <td colSpan={6} className="pb-2.5">
                    <span className="sr-only">{row.name}: </span>
                    <SuspicionMark reasons={row.counted!.result!.suspicions} />
                  </td>
                </tr>
              )}
            </tbody>
          ))}
        </table>
      ) : (
        <ul className="divide-y divide-line overflow-hidden rounded-box border border-line-strong">
          {rows.map((row) => (
            <li key={row.id}>
              <button
                type="button"
                onClick={() => setOpenId(row.id)}
                className="flex w-full items-center gap-2 px-4 py-3 text-left hover:bg-surface-hover"
              >
                <span className="flex min-w-0 grow flex-col gap-0.5">
                  <span className="font-medium wrap-anywhere">{row.name}</span>
                  <span className="flex flex-wrap items-center gap-x-4">
                    <NewestBuild row={row} />
                    {row.counted?.result && (
                      <span>
                        <Points
                          result={row.counted.result}
                          totalCredits={exercise.totalCredits}
                          unit=" points"
                        />
                      </span>
                    )}
                  </span>
                  <SuspicionMark
                    reasons={row.counted?.result?.suspicions ?? []}
                  />
                  {isExtended(row, exercise.dueDate) && (
                    <span className="text-sm text-fg-muted">
                      Extended to {formatDate(row.dueDate!)}
                    </span>
                  )}
                </span>
                <ChevronRight className="flex-none text-fg-muted" />
              </button>
            </li>
          ))}
        </ul>
      )}

      {notStarted.length > 0 && (
        <details>
          <summary className="flex min-h-tap cursor-pointer items-center text-fg-muted">
            {plural(notStarted.length, "student has", "students have")} not
            started
          </summary>
          <p className="wrap-anywhere">
            {notStartedNames.join(", ")}
            {unnamed > 0 && ` and ${formatNumber(unnamed)} more`}
          </p>
        </details>
      )}

      <StudentDialog
        // a new student starts with the details closed
        key={openId}
        _participation={open ?? null}
        _exercise={exercise}
        name={open ? nameOf(open.userId) : ""}
        isAdmin={isAdmin}
        isReleased={isReleased}
        onChange={onChange}
        onClose={() => setOpenId(null)}
      />
    </div>
  );
}

type Result = {
  readonly buildFailed: boolean;
  readonly credits: number;
  readonly maxCredits: number;
  readonly unreleasedTests: number;
};

const isSuspicious = (participation: {
  readonly counted?: {
    readonly result?: { readonly suspicions: readonly string[] } | null;
  } | null;
}) => !!participation.counted?.result?.suspicions.length;

/** The maximum is lower while hidden tests have not run. */
function Points({
  result,
  totalCredits,
  unit = "",
}: {
  result: Result;
  totalCredits: number;
  unit?: string;
}) {
  const max = formatNumber(reachable(result, totalCredits));
  return (
    <>
      {max !== "0" && (
        <>
          <span className="font-medium">{formatNumber(result.credits)}</span> of{" "}
          {max}
          {unit}
        </>
      )}
      {!result.buildFailed && result.unreleasedTests > 0 && (
        <span className="block text-sm text-fg-muted">
          {plural(result.unreleasedTests, "hidden test")} not run yet
        </span>
      )}
    </>
  );
}

type Row = {
  readonly dueDate?: string | null;
  readonly submissions: readonly {
    readonly build: Parameters<typeof BuildState>[0]["_build"];
  }[];
};

function NewestBuild({ row }: { row: Row }) {
  const newest = row.submissions[0];
  return newest ? (
    <BuildState _build={newest.build} />
  ) : (
    <span className="text-fg-muted">Nothing submitted</span>
  );
}

function isExtended(row: Row, exerciseDueDate: string | null | undefined) {
  return (
    !!row.dueDate &&
    !!exerciseDueDate &&
    Date.parse(row.dueDate) !== Date.parse(exerciseDueDate)
  );
}

function DueDate({
  row,
  exerciseDueDate,
}: {
  row: Row;
  exerciseDueDate: string | null | undefined;
}) {
  if (!row.dueDate) return <span className="text-fg-muted">None</span>;
  return (
    <>
      {formatDate(row.dueDate)}
      {isExtended(row, exerciseDueDate) && (
        <span className="block text-sm text-fg-muted">Extended</span>
      )}
    </>
  );
}
