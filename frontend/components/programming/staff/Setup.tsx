import type { SetupFragment$key } from "@/__generated__/SetupFragment.graphql";
import type { SetupRebuildMutation } from "@/__generated__/SetupRebuildMutation.graphql";
import { useConfirmation } from "@/src/useConfirmation";
import { Alert, Button } from "@mui/material";
import { type ReactNode, useState } from "react";
import { graphql, useFragment, useMutation } from "react-relay";
import { errorText } from "@/src/request";
import { formatNumber, plural } from "../format";
import { RepositoryCard } from "./RepositoryCard";
import { SetupChecklist } from "./SetupChecklist";

/** What staff prepare before students can start: repositories and builds. */
export function Setup({
  _exercise,
  isAdmin,
  onChange,
}: {
  _exercise: SetupFragment$key;
  isAdmin: boolean;
  onChange: () => Promise<void>;
}) {
  const exercise = useFragment(
    graphql`
      fragment SetupFragment on ProgrammingExercise {
        assessmentId
        ideAvailable
        totalCredits
        ...SetupChecklistFragment
        setup {
          buildImage
          buildPhases {
            name
            studentMessage
          }
          hiddenTests
          network
          timeoutSeconds
          cpuMillis
          memoryMb
          repositories {
            id
            kind
            ...RepositoryCardFragment
          }
          templateBuild {
            id
            ...RepositoryCardBuildFragment
          }
          solutionBuild {
            id
            ...RepositoryCardBuildFragment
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
  const setup = exercise.setup!;
  const submitted = setup.participations.filter((p) => p.counted).length;

  return (
    <div className="flex flex-col gap-8">
      <SetupChecklist _exercise={exercise} />

      <Section
        title="Repositories"
        text={
          isAdmin
            ? "Every push to the branch main builds the template and the solution with the tests."
            : "Tutors can read these repositories. Only administrators of the course can push."
        }
      >
        <div className="flex flex-col gap-3">
          {setup.repositories.map((repository) => (
            <RepositoryCard
              key={repository.id}
              _repository={repository}
              _build={
                repository.kind === "TEMPLATE"
                  ? setup.templateBuild
                  : repository.kind === "SOLUTION"
                    ? setup.solutionBuild
                    : null
              }
              assessmentId={exercise.assessmentId}
              ideAvailable={exercise.ideAvailable}
              totalCredits={exercise.totalCredits}
              onChange={onChange}
            />
          ))}
        </div>
      </Section>

      <Section title="Build settings">
        <dl className="grid gap-x-6 gap-y-1 sm:grid-cols-[max-content_minmax(0,1fr)]">
          <Setting name="Image">
            <code className="font-mono text-sm">{setup.buildImage}</code>
          </Setting>
          <Setting name="Phases">
            {setup.buildPhases.map((phase) => phase.name).join(", then ")}
            {setup.buildPhases.map(
              (phase) =>
                phase.studentMessage && (
                  <span
                    key={phase.name}
                    className="block text-sm text-fg-muted wrap-anywhere"
                  >
                    If “{phase.name}” fails, students read: “
                    {phase.studentMessage}”
                  </span>
                ),
            )}
          </Setting>
          <Setting name="Hidden tests">
            {setup.hiddenTests ? (
              <>
                In{" "}
                <code className="font-mono text-sm">{setup.hiddenTests}</code>{" "}
                of the tests repository
              </>
            ) : (
              "No directory of their own"
            )}
          </Setting>
          <Setting name="Limits">
            {plural(setup.timeoutSeconds, "second")},{" "}
            {plural(setup.cpuMillis / 1000, "CPU core")},{" "}
            {formatNumber(setup.memoryMb)} MiB of memory
          </Setting>
          <Setting name="Internet">
            {setup.network === "EGRESS" ? "Allowed" : "No access"}
          </Setting>
        </dl>
      </Section>

      {isAdmin && (
        <Section
          title="Build all hand-ins again"
          text="After a change of the tests repository or of the build settings, results of students stay as they are until you build them again. A change of weights or visibility does not need this."
        >
          <RebuildAll
            assessmentId={exercise.assessmentId}
            count={submitted}
            onChange={onChange}
          />
        </Section>
      )}
    </div>
  );
}

function RebuildAll({
  assessmentId,
  count,
  onChange,
}: {
  assessmentId: string;
  /** Number of students with a submission that counts. */
  count: number;
  onChange: () => Promise<void>;
}) {
  const confirm = useConfirmation();
  const [message, setMessage] = useState<{
    severity: "success" | "error";
    text: string;
  } | null>(null);
  const [rebuild, isRebuilding] = useMutation<SetupRebuildMutation>(graphql`
    mutation SetupRebuildMutation($assessmentId: UUID!) {
      rebuildProgrammingExercise(assessmentId: $assessmentId)
    }
  `);

  async function onClick() {
    const isSure = await confirm({
      title: "Build all hand-ins again",
      confirmText: "Build again",
      message: `This builds the counted hand-in of ${plural(count, "student")} again. Their points can change.`,
    });
    if (!isSure) return;
    setMessage(null);
    rebuild({
      variables: { assessmentId },
      onCompleted: ({ rebuildProgrammingExercise: queued }) => {
        setMessage({
          severity: "success",
          text: `${plural(queued, "build")} queued.`,
        });
        void onChange();
      },
      onError: (error) =>
        setMessage({ severity: "error", text: errorText(error) }),
    });
  }

  return (
    <div className="flex flex-col items-start gap-3">
      <Button
        variant="outlined"
        color="inherit"
        disabled={count === 0}
        loading={isRebuilding}
        onClick={onClick}
      >
        {count === 0
          ? "No hand-ins yet"
          : `Build ${plural(count, "hand-in")} again`}
      </Button>
      {message && <Alert severity={message.severity}>{message.text}</Alert>}
    </div>
  );
}

function Section({
  title,
  text,
  children,
}: {
  title: string;
  text?: string;
  children: ReactNode;
}) {
  return (
    <section className="flex flex-col gap-3">
      <div>
        <h2 className="text-[19px]/6 font-medium">{title}</h2>
        {text && <p className="mt-1 max-w-prose text-fg-muted">{text}</p>}
      </div>
      {children}
    </section>
  );
}

function Setting({ name, children }: { name: string; children: ReactNode }) {
  return (
    <div className="contents">
      <dt className="text-fg-muted max-sm:mt-1">{name}</dt>
      <dd className="wrap-anywhere">{children}</dd>
    </div>
  );
}
