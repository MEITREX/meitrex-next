import { QuizPlayerSubmitMutation } from "@/__generated__/QuizPlayerSubmitMutation.graphql";
import { Card } from "@/components/ui/Card";
import {
  CheckCircleOutlined,
  ChevronRight,
  ErrorOutlined,
  RadioButtonUncheckedOutlined,
} from "@mui/icons-material";
import { Alert, Button, LinearProgress } from "@mui/material";
import { useEffect, useRef, useState } from "react";
import { graphql, useMutation } from "react-relay";
import {
  type Answer,
  type AnswerState,
  answerState,
  type QuizProgress,
  toAnswerInput,
  useQuizProgress,
} from "./answers";
import { errorText } from "@/src/request";
import { QuestionInput } from "./inputs/QuestionInput";
import {
  QUESTION_KIND_LABELS,
  type QuestionData,
  readQuestion,
} from "./questionData";
import { outdatedQuestionsText } from "./outdatedQuestions";
import { QuestionHint } from "./QuestionHint";

export type Submission = {
  answers: Record<string, Answer>;
  submittedAt: number;
  success: boolean;
  correctness: number;
  hintsUsed: number;
  results: {
    questionId: string;
    isCorrect: boolean;
    /** Null if the course keeps the solutions secret. */
    solution: QuestionData | null;
  }[];
};

/** Why the questions were loaded again, and what was entered until then. */
export type Restart = { reason: string; progress: QuizProgress };

/**
 * Asks the questions one by one, shows an overview and submits all answers at
 * once. The server judges them; nothing here knows the solutions.
 */
export function QuizPlayer({
  quizId,
  userId,
  questions,
  requiredCorrectAnswers,
  canGenerateHints,
  restart,
  onSubmitted,
  onReload,
}: {
  quizId: string;
  userId: string;
  questions: QuestionData[];
  requiredCorrectAnswers: number;
  canGenerateHints: boolean;
  /** Set if the questions had changed when the answers were submitted. */
  restart: Restart | null;
  onSubmitted: (submission: Submission) => void;
  /** Loads the questions again; the answers given so far are kept. */
  onReload: (restart: Restart | null) => void;
}) {
  const { progress, setProgress, clear, wasRestored } = useQuizProgress(
    userId,
    quizId,
    questions,
    restart?.progress ?? null,
  );
  const { answers, hints, position } = progress;
  const [firstPosition] = useState(position);
  const [error, setError] = useState<string | null>(null);
  const [submit, isSubmitting] = useMutation<QuizPlayerSubmitMutation>(graphql`
    mutation QuizPlayerSubmitMutation($input: SubmitQuizAnswersInput!) {
      submitQuizAnswers(input: $input) {
        feedback {
          success
          correctness
          hintsUsed
        }
        questions {
          questionId
          correct
          solution {
            ...questionDataFragment
          }
        }
      }
    }
  `);

  const question = questions[position];
  const states = questions.map(({ id }, i) =>
    answerState(questions[i], answers[id]),
  );
  const neededCount = Math.min(requiredCorrectAnswers, questions.length);
  const answeredCount = states.filter((state) => state === "answered").length;

  // Move to the new question for keyboard and screen reader, not on arrival.
  const headingRef = useRef<HTMLHeadingElement>(null);
  const shownPosition = useRef(position);
  useEffect(() => {
    if (shownPosition.current === position) return;
    shownPosition.current = position;
    headingRef.current?.focus();
  }, [position]);

  useEffect(() => {
    if (restart) headingRef.current?.focus();
  }, [restart]);

  const goTo = (next: number) =>
    setProgress((prev) => ({ ...prev, position: next }));

  const startOver = (reason: string) =>
    onReload({ reason, progress: { ...progress, position: 0 } });

  function handleSubmit() {
    setError(null);
    submit({
      variables: {
        input: {
          quizId,
          answers: questions.map((item) =>
            toAnswerInput(item, answers[item.id], item.id in hints),
          ),
        },
      },
      onCompleted({ submitQuizAnswers: { feedback, questions: results } }) {
        clear();
        onSubmitted({
          answers,
          submittedAt: Date.now(),
          success: feedback.success,
          correctness: feedback.correctness,
          hintsUsed: feedback.hintsUsed,
          results: results.map((result) => ({
            questionId: result.questionId,
            isCorrect: result.correct,
            solution: result.solution ? readQuestion(result.solution) : null,
          })),
        });
      },
      onError(error) {
        const reason = outdatedQuestionsText(error);
        if (reason) startOver(reason);
        else setError(errorText(error));
      },
    });
  }

  return (
    <div className="flex max-w-3xl flex-col gap-5">
      <div>
        <div className="mb-2 flex flex-wrap items-baseline justify-between gap-x-4">
          <h2
            ref={headingRef}
            tabIndex={-1}
            className="scroll-mt-24 text-[19px]/6 font-medium outline-hidden"
          >
            {question
              ? `Question ${position + 1} of ${questions.length}`
              : "Your answers"}
          </h2>
          <span className="text-sm text-fg-muted">
            {answeredCount} of {questions.length} answered
          </span>
        </div>
        <LinearProgress
          variant="determinate"
          aria-label="Answered questions"
          value={(answeredCount / questions.length) * 100}
        />
      </div>

      {restart
        ? position === 0 && (
            <Alert severity="info">
              {restart.reason} Your answers were not submitted. Please go
              through the questions again; what you entered for questions that
              are still here was kept.
            </Alert>
          )
        : wasRestored &&
          position === firstPosition && (
            <p className="text-sm text-fg-muted">
              This browser kept the answers you gave earlier.
            </p>
          )}

      {question ? (
        <form
          className="flex flex-col gap-5"
          onSubmit={(event) => {
            event.preventDefault();
            goTo(position + 1);
          }}
        >
          <Card className="flex flex-col gap-4">
            <span className="text-[13px] text-fg-muted">
              {QUESTION_KIND_LABELS[question.type]}
            </span>
            <QuestionInput
              key={question.id}
              question={question}
              answer={answers[question.id] ?? {}}
              onChange={(answer) =>
                setProgress((prev) => ({
                  ...prev,
                  answers: { ...prev.answers, [question.id]: answer },
                }))
              }
            />
            <QuestionHint
              key={`hint-${question.id}`}
              question={question}
              canGenerate={canGenerateHints}
              openedHint={hints[question.id]}
              onOpen={(text) =>
                setProgress((prev) => ({
                  ...prev,
                  hints: { ...prev.hints, [question.id]: text },
                }))
              }
              onOutdated={startOver}
            />
          </Card>
          <div className="flex justify-between gap-2">
            <Button
              variant="outlined"
              disabled={position === 0}
              onClick={() => goTo(position - 1)}
            >
              Back
            </Button>
            <Button type="submit" variant="contained">
              {position + 1 < questions.length ? "Next" : "Check my answers"}
            </Button>
          </div>
        </form>
      ) : (
        <>
          <ol className="flex flex-col divide-y divide-line rounded-card border border-line-strong">
            {questions.map((item, i) => (
              <li key={item.id}>
                <button
                  type="button"
                  onClick={() => goTo(i)}
                  className="flex min-h-12 w-full items-center gap-3 px-4 py-2 text-left bg-transparent hover:bg-surface-hover"
                >
                  <StateIcon state={states[i]} />
                  <span className="grow">Question {i + 1}</span>
                  <span className="text-sm text-fg-muted">
                    {STATE_LABELS[states[i]]}
                  </span>
                  <ChevronRight className="text-fg-subtle" />
                </button>
              </li>
            ))}
          </ol>
          {answeredCount < questions.length && (
            <Alert severity="warning">
              Questions without a complete answer count as wrong.
            </Alert>
          )}
          <p className="text-fg-muted">
            You need {neededCount} right{" "}
            {neededCount === 1 ? "answer" : "answers"} to pass. After you
            submit, you cannot change your answers any more.
          </p>
          {error && (
            <Alert
              severity="error"
              action={
                <Button color="inherit" onClick={() => onReload(null)}>
                  Load the questions again
                </Button>
              }
            >
              {error}
            </Alert>
          )}
          <div className="flex justify-between gap-2">
            <Button
              variant="outlined"
              disabled={isSubmitting}
              onClick={() => goTo(questions.length - 1)}
            >
              Back
            </Button>
            <Button
              variant="contained"
              loading={isSubmitting}
              onClick={handleSubmit}
            >
              Submit
            </Button>
          </div>
        </>
      )}
    </div>
  );
}

const STATE_LABELS: Record<AnswerState, string> = {
  answered: "Answered",
  incomplete: "Incomplete",
  unanswered: "Not answered",
};

function StateIcon({ state }: { state: AnswerState }) {
  if (state === "answered") return <CheckCircleOutlined color="success" />;
  if (state === "incomplete") return <ErrorOutlined color="warning" />;
  return <RadioButtonUncheckedOutlined className="text-fg-subtle" />;
}
