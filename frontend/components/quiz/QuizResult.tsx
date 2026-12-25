import { StudyMaterialButton } from "@/components/quiz/StudyMaterial";
import { Card } from "@/components/ui/Card";
import {
  CancelOutlined,
  CheckCircleOutlined,
  Replay,
} from "@mui/icons-material";
import { Button } from "@mui/material";
import { useEffect, useRef, useState } from "react";
import Confetti from "react-confetti";
import type { QuestionData } from "./questionData";
import { QuestionReview } from "./QuestionReview";
import type { Submission } from "./QuizPlayer";
import { QuizTutorFeedback } from "./QuizTutorFeedback";

/** The correction by the server: the overall result, then every question. */
export function QuizResult({
  quizId,
  courseId,
  userId,
  questions,
  submission,
  hasTutorFeedback,
  onRetry,
}: {
  quizId: string;
  courseId: string;
  userId: string;
  questions: QuestionData[];
  submission: Submission;
  hasTutorFeedback: boolean;
  onRetry: () => void;
}) {
  const { success, correctness, hintsUsed, results, answers } = submission;
  const correctCount = results.filter(({ isCorrect }) => isCorrect).length;

  const headingRef = useRef<HTMLHeadingElement>(null);
  useEffect(() => headingRef.current?.focus(), []);

  return (
    <div className="flex max-w-3xl flex-col gap-5">
      {success && <CelebrationConfetti />}
      <section
        className={`flex flex-col gap-1 rounded-card p-5 ${success ? "bg-success-soft" : "bg-surface-muted"}`}
      >
        <h2
          ref={headingRef}
          tabIndex={-1}
          className="flex items-center gap-2 text-[19px]/6 font-medium outline-hidden"
        >
          {success ? (
            <CheckCircleOutlined color="success" />
          ) : (
            <CancelOutlined color="error" />
          )}
          {success ? "Passed. Congratulations!" : "Not passed yet"}
        </h2>
        <p>
          {correctCount} of {questions.length} questions right (
          {Math.round(correctness * 100)}%), {hintsUsed}{" "}
          {hintsUsed === 1 ? "hint" : "hints"} used.
        </p>
        <div className="mt-3 flex flex-wrap gap-2">
          {/* A full page load, because the progress of the course changed. */}
          <Button variant="contained" href={`/courses/${courseId}`}>
            Back to the course
          </Button>
          <Button variant="outlined" startIcon={<Replay />} onClick={onRetry}>
            Try again
          </Button>
        </div>
      </section>

      {hasTutorFeedback && (
        <QuizTutorFeedback
          quizId={quizId}
          userId={userId}
          submittedAt={submission.submittedAt}
        />
      )}

      {questions.map((question, i) => {
        const result = results.find((item) => item.questionId === question.id);
        if (!result) return null;
        const { isCorrect, solution } = result;
        return (
          <Card as="section" key={question.id} className="flex flex-col gap-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="text-base font-medium">Question {i + 1}</h3>
              <span
                className={`flex items-center gap-1 text-sm font-medium ${isCorrect ? "text-success" : "text-error"}`}
              >
                {isCorrect ? (
                  <CheckCircleOutlined fontSize="small" />
                ) : (
                  <CancelOutlined fontSize="small" />
                )}
                {isCorrect ? "Right" : "Wrong"}
              </span>
            </div>
            <QuestionReview
              question={solution ?? question}
              answer={answers[question.id] ?? {}}
              hasSolution={solution !== null}
              isCorrect={isCorrect}
            />
            <StudyMaterialButton segmentId={question.id} />
          </Card>
        );
      })}
    </div>
  );
}

function CelebrationConfetti() {
  const [size] = useState(() =>
    window.matchMedia("(prefers-reduced-motion: reduce)").matches
      ? null
      : { width: window.innerWidth, height: window.innerHeight },
  );
  return (
    size && (
      <Confetti
        {...size}
        recycle={false}
        style={{ position: "fixed", pointerEvents: "none", zIndex: 1300 }}
      />
    )
  );
}
