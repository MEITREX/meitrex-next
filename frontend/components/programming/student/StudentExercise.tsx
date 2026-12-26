import type { StudentExerciseFragment$key } from "@/__generated__/StudentExerciseFragment.graphql";
import type { StudentExerciseStartMutation } from "@/__generated__/StudentExerciseStartMutation.graphql";
import { Alert, Button } from "@mui/material";
import { useState } from "react";
import { graphql, useFragment, useMutation } from "react-relay";
import { useReopened } from "@/src/navigation";
import { errorText } from "@/src/request";
import { formatDate, isPast } from "../format";
import { Markdown } from "../Markdown";
import { useWhenPassed } from "../useDates";
import { Results } from "./Results";
import { Rules } from "./Rules";
import { TutorFeedback } from "./TutorFeedback";
import { Work } from "./Work";

/** The exercise as students see it. */
export function StudentExercise({
  _content,
  isStaff,
  name,
  hasTutor,
  showsFeedback,
  userId,
  onChange,
}: {
  _content: StudentExerciseFragment$key;
  /** Staff who look at the student view may start at any time. */
  isStaff: boolean;
  name: string;
  hasTutor: boolean;
  showsFeedback: boolean;
  userId: string;
  /** Loads the exercise again. */
  onChange: () => Promise<void>;
}) {
  const content = useFragment(
    graphql`
      fragment StudentExerciseFragment on AssignmentAssessment {
        id
        isAvailableToBeWorkedOn
        assignment {
          ...RulesFragment
          programmingExercise {
            problemStatement
            ready
            releaseDate
            dueDate
            myParticipation {
              id
              dueDate
              counted {
                id
              }
            }
            ...WorkFragment
            ...ResultsFragment
          }
        }
      }
    `,
    _content,
  );
  const [hasJustStarted, setHasJustStarted] = useState(false);
  const exercise = content.assignment!.programmingExercise!;
  const participation = exercise.myParticipation;
  const dueDate = participation ? participation.dueDate : exercise.dueDate;
  useWhenPassed([exercise.releaseDate, dueDate], onChange);
  useReopened(() => void onChange());

  // The server checks the same in this order.
  const obstacle =
    exercise.releaseDate && !isPast(exercise.releaseDate)
      ? `This exercise opens on ${formatDate(exercise.releaseDate)}.`
      : exercise.dueDate && isPast(exercise.dueDate)
        ? "The due date has passed, so you can't start any more."
        : !content.isAvailableToBeWorkedOn
          ? "This exercise is not open yet. Finish the earlier contents of the course first."
          : !exercise.ready
            ? "The exercise is still being prepared. Please try again later."
            : null;

  return (
    <div className="flex max-w-4xl flex-col gap-6">
      {participation ? null : obstacle && !isStaff ? (
        <Alert severity="info">{obstacle}</Alert>
      ) : (
        <Start
          assessmentId={content.id}
          onStarted={() => {
            setHasJustStarted(true);
            return onChange();
          }}
        />
      )}

      {participation && (
        <Work
          _exercise={exercise}
          takesFocus={hasJustStarted}
          onChange={onChange}
        />
      )}

      {exercise.problemStatement.trim() && (
        <section aria-labelledby="task" className="flex flex-col gap-2">
          <h2
            id="task"
            // A text with a title of its own needs no second one above it.
            className={
              /^\s*#/.test(exercise.problemStatement)
                ? "sr-only"
                : "text-[19px]/6 font-medium"
            }
          >
            Task
          </h2>
          <Markdown>{exercise.problemStatement}</Markdown>
        </section>
      )}

      <Rules _assignment={content.assignment!} dueDate={dueDate} />

      {participation && (
        <Results
          _exercise={exercise}
          name={name}
          hasTutor={hasTutor}
          onChange={onChange}
        />
      )}

      {showsFeedback && participation?.counted && (
        <TutorFeedback assessmentId={content.id} userId={userId} />
      )}
    </div>
  );
}

function Start({
  assessmentId,
  onStarted,
}: {
  assessmentId: string;
  onStarted: () => Promise<void>;
}) {
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [start, isStarting] = useMutation<StudentExerciseStartMutation>(graphql`
    mutation StudentExerciseStartMutation($assessmentId: UUID!) {
      startProgrammingExercise(assessmentId: $assessmentId) {
        id
      }
    }
  `);

  return (
    <div className="flex flex-col items-start gap-2">
      <Button
        variant="contained"
        loading={isStarting || isLoading}
        onClick={() => {
          setError(null);
          start({
            variables: { assessmentId },
            onError: setError,
            onCompleted: () => {
              setIsLoading(true);
              void onStarted().finally(() => setIsLoading(false));
            },
          });
        }}
      >
        Start exercise
      </Button>
      <p className="text-sm text-fg-muted">
        You get a git repository of your own with the code to start from.
      </p>
      {error != null && <Alert severity="error">{errorText(error)}</Alert>}
    </div>
  );
}
