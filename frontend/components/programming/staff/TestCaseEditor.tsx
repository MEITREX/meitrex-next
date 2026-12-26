import type { TestCaseEditorFragment$key } from "@/__generated__/TestCaseEditorFragment.graphql";
import type { TestCaseEditorItemsFragment$key } from "@/__generated__/TestCaseEditorItemsFragment.graphql";
import type { TestCaseEditorMutation } from "@/__generated__/TestCaseEditorMutation.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { useConfirmation } from "@/src/useConfirmation";
import { Alert, Button } from "@mui/material";
import { useState } from "react";
import { graphql, useFragment, useMutation } from "react-relay";
import { errorText } from "@/src/request";
import { TamperNote } from "../build/Suspicions";
import { isPast, plural } from "../format";
import {
  type Draft,
  type ItemOption,
  parseWeight,
  TestCaseRow,
} from "./TestCaseRow";

/** Weight, visibility and names of the tests, which decide about points. */
export function TestCaseEditor({
  _exercise,
  _content,
  isAdmin,
  onSaved,
}: {
  _exercise: TestCaseEditorFragment$key;
  _content: TestCaseEditorItemsFragment$key;
  isAdmin: boolean;
  onSaved: () => Promise<void>;
}) {
  const exercise = useFragment(
    graphql`
      fragment TestCaseEditorFragment on ProgrammingExercise {
        assessmentId
        totalCredits
        dueDate
        setup {
          hiddenTests
          testCases {
            id
            name
            displayName
            weight
            visibility
            itemId
            active
            heldBack
          }
          participations {
            id
            counted {
              id
            }
          }
        }
      }
    `,
    _exercise,
  );
  const { items } = useFragment(
    graphql`
      fragment TestCaseEditorItemsFragment on AssignmentAssessment {
        items {
          id
          associatedSkills {
            id
            skillName
          }
        }
      }
    `,
    _content,
  );
  const [save, isSaving] = useMutation<TestCaseEditorMutation>(graphql`
    mutation TestCaseEditorMutation(
      $assessmentId: UUID!
      $input: [ProgrammingTestCaseInput!]!
    ) {
      updateProgrammingTestCases(assessmentId: $assessmentId, input: $input) {
        id
        displayName
        weight
        visibility
        itemId
      }
    }
  `);
  const confirm = useConfirmation();
  const [error, setError] = useState<unknown>(null);
  const [isSaved, setIsSaved] = useState(false);
  /** Only the tests that were changed. */
  const [drafts, setDrafts] = useState<Record<string, Draft>>({});

  const setup = exercise.setup!;
  const tests = setup.testCases.filter((test) => test.active);
  const removed = setup.testCases.filter((test) => !test.active);
  // As on the server: a new test may be a hidden one with another name.
  const startsHidden = setup.testCases.some(
    (test) => test.visibility === "AFTER_DUE_DATE" && !test.heldBack,
  );
  const submitted = setup.participations.filter((p) => p.counted).length;

  const current = tests.map(
    (test): Draft =>
      drafts[test.id] ?? {
        displayName: test.displayName ?? "",
        weight: String(test.weight),
        visibility: test.visibility,
        itemId: test.itemId ?? null,
      },
  );
  const totalWeight = current.reduce(
    (sum, draft) =>
      draft.visibility === "NEVER" ? sum : sum + (parseWeight(draft) ?? 0),
    0,
  );
  const changed = tests.filter((test) => drafts[test.id]);
  const isValid = current.every((draft) => parseWeight(draft) !== null);
  const options: ItemOption[] = items.map((item, index) => ({
    id: item.id,
    label:
      item.associatedSkills.map((skill) => skill.skillName).join(", ") ||
      `Skills ${index + 1}`,
  }));

  /** Why the code of students can read a hidden test, or null. */
  function readable(test: (typeof tests)[number], draft: Draft) {
    const { hiddenTests } = setup;
    if (draft.visibility === "ALWAYS") return null;
    if (hiddenTests && test.heldBack && exercise.dueDate) return null;
    const how = !hiddenTests
      ? "Name a directory for hidden tests under “Edit”, and move the test there."
      : !test.heldBack
        ? `Move it to the directory ${hiddenTests} of the tests repository.`
        : "Set a due date, so that hidden tests can run after it.";
    return `The code of students can read this test, because it runs with every hand-in. ${how}`;
  }

  function change(id: string, draft: Draft) {
    setIsSaved(false);
    setDrafts({ ...drafts, [id]: draft });
  }

  async function onSave() {
    const isSure =
      submitted === 0 ||
      (await confirm({
        title: "Change the grading",
        confirmText: "Change",
        message: `The points of ${plural(submitted, "student")} are worked out again from the stored test results. No builds are needed.`,
      }));
    if (!isSure) return;
    setError(null);
    save({
      variables: {
        assessmentId: exercise.assessmentId,
        input: changed.map((test) => {
          const draft = drafts[test.id];
          return {
            id: test.id,
            displayName: draft.displayName.trim() || null,
            weight: parseWeight(draft) ?? 0,
            visibility: draft.visibility,
            itemId: draft.itemId,
          };
        }),
      },
      onError: setError,
      onCompleted: () => {
        setDrafts({});
        setIsSaved(true);
        void onSaved();
      },
    });
  }

  if (tests.length === 0) {
    return (
      <EmptyState title="No tests found yet">
        The list comes from the build of the solution. Push tests to the tests
        repository, and they appear here.
      </EmptyState>
    );
  }
  return (
    <div className="flex flex-col gap-4">
      <div className="flex max-w-prose flex-col gap-2 text-fg-muted">
        <p>
          A test gives its share of the {plural(exercise.totalCredits, "point")}{" "}
          according to its weight. A weight of 0 shows the test but gives no
          points.
        </p>
        <p>
          Changes work out all points again, without new builds. To rename or
          remove a test, change the tests repository.
        </p>
        <TamperNote />
      </div>
      {current.some((draft) => draft.visibility === "AFTER_DUE_DATE") && (
        <Alert severity="info">
          Some results are shown only after the due date. Until then the
          exercise is not marked as learned, so as a required content it keeps
          the next stage locked.
          {startsHidden && " Tests that you add from now on start hidden, too."}
        </Alert>
      )}
      {totalWeight === 0 && (
        <Alert severity="warning">
          All weights are 0, so nobody can get points.
        </Alert>
      )}

      {isAdmin && options.length === 1 && (
        <Button
          color="inherit"
          variant="outlined"
          sx={{ alignSelf: "flex-start" }}
          disabled={current.every((draft) => draft.itemId)}
          onClick={() => {
            setIsSaved(false);
            setDrafts(
              Object.fromEntries(
                tests.map((test, index) => [
                  test.id,
                  { ...current[index], itemId: options[0].id },
                ]),
              ),
            );
          }}
        >
          Use all tests for the skills of the exercise
        </Button>
      )}

      <ul className="flex flex-col gap-3">
        {tests.map((test, index) => (
          <TestCaseRow
            key={test.id}
            name={test.name}
            draft={current[index]}
            share={
              totalWeight > 0 && current[index].visibility !== "NEVER"
                ? ((parseWeight(current[index]) ?? 0) / totalWeight) *
                  exercise.totalCredits
                : 0
            }
            hasDueDate={!!exercise.dueDate}
            isHeldBack={
              test.heldBack &&
              !!setup.hiddenTests &&
              !!exercise.dueDate &&
              !isPast(exercise.dueDate)
            }
            warning={readable(test, current[index])}
            items={options}
            isReadOnly={!isAdmin}
            onChange={(draft) => change(test.id, draft)}
          />
        ))}
      </ul>

      {removed.length > 0 && (
        <p className="text-sm text-fg-muted wrap-anywhere">
          No longer in the tests repository, and not counted:{" "}
          {removed.map((test) => test.name).join(", ")}
        </p>
      )}

      {error != null && <Alert severity="error">{errorText(error)}</Alert>}
      {isSaved && changed.length === 0 && (
        <Alert severity="success">
          Saved. All points were worked out again.
        </Alert>
      )}
      {isAdmin && (
        <div
          className={`-mx-1 flex flex-wrap gap-2 bg-surface px-1 py-3 ${changed.length > 0 ? "sticky bottom-0 z-10 wide:-bottom-6" : ""}`}
        >
          <Button
            variant="contained"
            disabled={changed.length === 0 || !isValid}
            loading={isSaving}
            onClick={onSave}
          >
            {changed.length === 0
              ? "No changes"
              : `Save ${plural(changed.length, "change")}`}
          </Button>
          {changed.length > 0 && (
            <Button color="inherit" onClick={() => setDrafts({})}>
              Discard
            </Button>
          )}
        </div>
      )}
    </div>
  );
}
