import type { StudentDialogExerciseFragment$key } from "@/__generated__/StudentDialogExerciseFragment.graphql";
import type { StudentDialogFragment$key } from "@/__generated__/StudentDialogFragment.graphql";
import type { StudentDialogQuery } from "@/__generated__/StudentDialogQuery.graphql";
import { AppDialog } from "@/components/ui/AppDialog";
import { EmptyState } from "@/components/ui/EmptyState";
import { LoadingState } from "@/components/ui/LoadingState";
import { Alert, Button } from "@mui/material";
import { type ReactNode, Suspense, useState } from "react";
import { graphql, useFragment, useLazyLoadQuery } from "react-relay";
import { SubmissionList } from "../build/SubmissionList";
import { useRequestBuild } from "../build/useRequestBuild";
import { GitAccessPanel } from "../GitAccessPanel";
import { ExtensionForm } from "./ExtensionForm";

/** Submissions, extension and repository of one student. */
export function StudentDialog({
  _participation,
  _exercise,
  name,
  isAdmin,
  isReleased,
  onChange,
  onClose,
}: {
  /** The dialog is open if there is one. */
  _participation: StudentDialogFragment$key | null;
  _exercise: StudentDialogExerciseFragment$key;
  name: string;
  isAdmin: boolean;
  /** The results of hidden tests were shown to everybody. */
  isReleased: boolean;
  onChange: () => Promise<void>;
  onClose: () => void;
}) {
  const participation = useFragment(
    graphql`
      fragment StudentDialogFragment on ProgrammingParticipation {
        id
        dueDate
        repository {
          id
          cloneUrl
        }
        counted {
          id
          build {
            submissionId
            state
          }
        }
        submissions(first: 1) {
          id
          build {
            submissionId
            state
          }
        }
      }
    `,
    _participation,
  );
  const exercise = useFragment(
    graphql`
      fragment StudentDialogExerciseFragment on ProgrammingExercise {
        assessmentId
        ideAvailable
        totalCredits
        dueDate
      }
    `,
    _exercise,
  );
  const newest = participation?.submissions[0];

  return (
    <AppDialog open={!!participation} size="md" title={name} onClose={onClose}>
      {participation && (
        <div className="flex flex-col gap-6">
          <Section title="Hand-ins">
            <Suspense fallback={<LoadingState />}>
              <Submissions
                participationId={participation.id}
                newestKey={newest ? `${newest.id} ${newest.build.state}` : ""}
                countedId={participation.counted?.id}
                totalCredits={exercise.totalCredits}
                isReleased={isReleased}
              />
            </Suspense>
            {(newest?.build.state === "ERROR" ||
              participation.counted?.build.state === "ERROR") && (
              <BuildAgain
                repositoryId={participation.repository.id}
                onChange={onChange}
              />
            )}
          </Section>
          <Section title="Due date">
            <ExtensionForm
              participationId={participation.id}
              dueDate={participation.dueDate}
              exerciseDueDate={exercise.dueDate}
              isAdmin={isAdmin}
              isReleased={isReleased}
            />
          </Section>
          <Section title="Repository">
            <p className="text-fg-muted">
              Staff can read the code of students, but not push to it.
            </p>
            <GitAccessPanel
              assessmentId={exercise.assessmentId}
              repositoryId={participation.repository.id}
              cloneUrl={participation.repository.cloneUrl}
              ideAvailable={exercise.ideAvailable}
            />
          </Section>
        </div>
      )}
    </AppDialog>
  );
}

function Submissions({
  participationId,
  newestKey,
  countedId,
  totalCredits,
  isReleased,
}: {
  participationId: string;
  /** Another one after a push or a build: then the list is loaded again. */
  newestKey: string;
  countedId: string | undefined;
  totalCredits: number;
  isReleased: boolean;
}) {
  const { programmingParticipation } = useLazyLoadQuery<StudentDialogQuery>(
    graphql`
      query StudentDialogQuery($id: UUID!) {
        programmingParticipation(id: $id) {
          id
          submissions(first: 100) {
            id
            ...SubmissionListFragment
          }
        }
      }
    `,
    { id: participationId },
    { fetchKey: newestKey, fetchPolicy: "store-and-network" },
  );
  const submissions = programmingParticipation?.submissions ?? [];

  return submissions.length > 0 ? (
    <SubmissionList
      _submissions={submissions}
      countedId={countedId}
      totalCredits={totalCredits}
      forStaff
      isReleased={isReleased}
    />
  ) : (
    <EmptyState title="Nothing submitted yet" />
  );
}

function BuildAgain({
  repositoryId,
  onChange,
}: {
  repositoryId: string;
  onChange: () => Promise<void>;
}) {
  const build = useRequestBuild(repositoryId, onChange);
  return (
    <div className="flex flex-col items-start gap-2">
      <Button
        variant="outlined"
        loading={build.isRequesting}
        onClick={build.requestBuild}
      >
        Build again
      </Button>
      {build.error && <Alert severity="error">{build.error}</Alert>}
    </div>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-2">
      <h3 className="text-base font-medium">{title}</h3>
      {children}
    </section>
  );
}
