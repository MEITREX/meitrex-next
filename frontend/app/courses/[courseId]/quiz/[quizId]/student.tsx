import { studentQuizQuery } from "@/__generated__/studentQuizQuery.graphql";
import { ContentTags } from "@/components/ContentTags";
import { PageError } from "@/components/PageError";
import { readQuestions } from "@/components/quiz/questionData";
import {
  QuizPlayer,
  type Restart,
  type Submission,
} from "@/components/quiz/QuizPlayer";
import { QuizResult } from "@/components/quiz/QuizResult";
import { StudyMaterialDrawer } from "@/components/quiz/StudyMaterial";
import { EmptyState } from "@/components/ui/EmptyState";
import { LoadingState } from "@/components/ui/LoadingState";
import { PageHeader } from "@/components/ui/PageHeader";
import { LockOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import { Link, useParams } from "@/src/navigation";
import { Suspense, useMemo, useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";

export default function StudentQuiz() {
  const { quizId, courseId } = useParams<{
    quizId: string;
    courseId: string;
  }>();
  const [{ attempt, restart }, setAttempt] = useState<{
    attempt: number;
    restart: Restart | null;
  }>({ attempt: 0, restart: null });

  return (
    <Suspense fallback={<LoadingState label="Loading the questions" />}>
      <Attempt
        key={`${quizId}-${attempt}`}
        quizId={quizId}
        courseId={courseId}
        attempt={attempt}
        restart={restart}
        onRestart={(restart) =>
          setAttempt((previous) => ({
            attempt: previous.attempt + 1,
            restart,
          }))
        }
      />
    </Suspense>
  );
}

function Attempt({
  quizId,
  courseId,
  attempt,
  restart,
  onRestart,
}: {
  quizId: string;
  courseId: string;
  attempt: number;
  restart: Restart | null;
  onRestart: (restart: Restart | null) => void;
}) {
  const [submission, setSubmission] = useState<Submission | null>(null);

  const { contentsByIds, currentUserInfo, publicSettings } =
    useLazyLoadQuery<studentQuizQuery>(
      graphql`
        query studentQuizQuery($id: UUID!, $courseId: UUID!) {
          currentUserInfo {
            id
          }
          publicSettings(courseId: $courseId) {
            key
            value
          }
          contentsByIds(ids: [$id]) {
            id
            isAvailableToBeWorkedOn
            metadata {
              name
              ...ContentTags
            }
            ... on QuizAssessment {
              quiz {
                assessmentId
                requiredCorrectAnswers
                selectedQuestions {
                  ...questionDataFragment
                }
              }
            }
          }
        }
      `,
      { id: quizId, courseId },
      // The server draws new questions after each submission, so the ones in
      // the store may belong to an earlier attempt.
      { fetchPolicy: "network-only", fetchKey: attempt },
    );

  const content = contentsByIds[0];
  const quiz = content?.quiz;
  const questions = useMemo(
    () => readQuestions(quiz?.selectedQuestions ?? []),
    [quiz],
  );

  if (!content) {
    return <PageError title="Quiz" message="This quiz does not exist." />;
  }
  if (!quiz) {
    return (
      <PageError
        title={content.metadata.name}
        message="This content is not a quiz."
      />
    );
  }

  const isOn = (key: string) =>
    publicSettings.some(
      (setting) => setting.key === key && String(setting.value) === "true",
    );
  const shared = {
    quizId,
    courseId,
    userId: currentUserInfo.id,
    questions,
  };
  const backToCourse = (
    <Button component={Link} href={`/courses/${courseId}`} variant="contained">
      Back to the course
    </Button>
  );

  return (
    <main>
      <PageHeader
        title={content.metadata.name}
        subtitle="Quiz"
        back={{ href: `/courses/${courseId}`, label: "Course" }}
      />
      <ContentTags metadata={content.metadata} />

      <div className="mt-5">
        {questions.length === 0 ? (
          content.isAvailableToBeWorkedOn ? (
            <EmptyState
              title="This quiz has no questions yet"
              action={backToCourse}
            >
              Your lecturers have not added any. Please come back later.
            </EmptyState>
          ) : (
            <EmptyState
              title="This quiz is locked"
              icon={<LockOutlined />}
              action={backToCourse}
            >
              It opens when its chapter has started and you have finished the
              stages before it.
            </EmptyState>
          )
        ) : submission ? (
          <>
            <StudyMaterialDrawer />
            <QuizResult
              {...shared}
              submission={submission}
              hasTutorFeedback={isOn("ai.proactive-feedback.available")}
              onRetry={() => onRestart(null)}
            />
          </>
        ) : (
          <QuizPlayer
            {...shared}
            requiredCorrectAnswers={quiz.requiredCorrectAnswers}
            canGenerateHints={isOn("ai.hints.available")}
            restart={restart}
            onSubmitted={setSubmission}
            onReload={onRestart}
          />
        )}
      </div>
    </main>
  );
}
