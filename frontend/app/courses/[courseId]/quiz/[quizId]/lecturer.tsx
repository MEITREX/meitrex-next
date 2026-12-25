import { allSkillsQuery } from "@/__generated__/allSkillsQuery.graphql";
import { lecturerEditQuizQuery } from "@/__generated__/lecturerEditQuizQuery.graphql";
import { PageError } from "@/components/PageError";
import { AddQuestionButton } from "@/components/quiz/AddQuestionButton";
import { errorText } from "@/src/request";
import { QuestionCard } from "@/components/quiz/QuestionCard";
import {
  type QuestionData,
  type QuestionKind,
  readQuestions,
} from "@/components/quiz/questionData";
import { QuestionDialog } from "@/components/quiz/QuestionDialog";
import { QuizHeader } from "@/components/quiz/QuizHeader";
import { useReload } from "@/components/quiz/useReload";
import { QuizModal } from "@/components/QuizModal";
import { EmptyState } from "@/components/ui/EmptyState";
import { Alert } from "@mui/material";
import { useParams } from "@/src/navigation";
import { useEffect, useState } from "react";
import { graphql, useLazyLoadQuery, useQueryLoader } from "react-relay";
import { AllSkillQuery } from "@/components/form-sections/item/allSkillsQuery";

const RootQuery = graphql`
  query lecturerEditQuizQuery($id: UUID!, $courseId: UUID!) {
    ...MediaRecordSelector

    contentsByIds(ids: [$id]) {
      ...QuizHeaderFragment

      id
      metadata {
        name
        chapterId
      }
      ... on QuizAssessment {
        quiz {
          ...QuizModalFragment
          assessmentId
          questionPool {
            ...questionDataFragment
          }
          requiredCorrectAnswers
          numberOfRandomlySelectedQuestions
          questionPoolingMode
        }
      }
    }
  }
`;

export default function LecturerQuiz() {
  const { quizId, courseId } = useParams<{
    quizId: string;
    courseId: string;
  }>();
  const [error, setError] = useState<unknown>(null);
  const [isEditingQuiz, setEditingQuiz] = useState(false);
  const [openQuestion, setOpenQuestion] = useState<
    QuestionData | QuestionKind | null
  >(null);

  const { contentsByIds, ...mediaRecords } =
    useLazyLoadQuery<lecturerEditQuizQuery>(
      RootQuery,
      { id: quizId, courseId },
      { fetchPolicy: "store-and-network" },
    );
  const [allSkillsQueryRef, loadAllSkills] =
    useQueryLoader<allSkillsQuery>(AllSkillQuery);
  useEffect(() => {
    loadAllSkills({ courseId });
  }, [courseId, loadAllSkills]);

  // New skills of a question become skills of the course as well.
  const [reload, isReloading] = useReload(
    [
      [RootQuery, { id: quizId, courseId }],
      [AllSkillQuery, { courseId }],
    ],
    setError,
  );

  const content = contentsByIds[0];
  if (!content) {
    return <PageError title="Quiz" message="This quiz does not exist." />;
  }
  const quiz = content.quiz;
  if (!quiz) {
    return (
      <PageError
        title={content.metadata.name}
        message="This content is not a quiz."
      />
    );
  }

  const questions = readQuestions(quiz.questionPool);

  return (
    <main>
      <QuizHeader
        content={content}
        onEdit={() => setEditingQuiz(true)}
        onError={setError}
      />

      <div className="mt-5 flex max-w-3xl flex-col gap-5">
        {error !== null && (
          <Alert severity="error" onClose={() => setError(null)}>
            {errorText(error)}
          </Alert>
        )}
        <Settings
          questionCount={questions.length}
          requiredCorrectAnswers={quiz.requiredCorrectAnswers}
          randomCount={
            quiz.questionPoolingMode === "RANDOM"
              ? (quiz.numberOfRandomlySelectedQuestions ?? questions.length)
              : null
          }
        />

        {questions.length === 0 ? (
          <EmptyState title="No questions yet">
            Students can take the quiz as soon as it has a question.
          </EmptyState>
        ) : (
          <ol className="flex flex-col gap-4">
            {questions.map((question, i) => (
              <QuestionCard
                key={question.id}
                question={question}
                position={i + 1}
                previous={questions[i - 1]}
                next={questions[i + 1]}
                assessmentId={quizId}
                isReloading={isReloading}
                onEdit={() => setOpenQuestion(question)}
                onChanged={reload}
                onError={setError}
              />
            ))}
          </ol>
        )}
        <div>
          <AddQuestionButton onChoose={setOpenQuestion} />
        </div>
      </div>

      {openQuestion !== null && (
        <QuestionDialog
          source={openQuestion}
          assessmentId={quizId}
          mediaRecords={mediaRecords}
          allSkillsQueryRef={allSkillsQueryRef}
          onSaved={reload}
          onClose={() => setOpenQuestion(null)}
        />
      )}
      {isEditingQuiz && (
        <QuizModal
          isOpen
          onClose={() => setEditingQuiz(false)}
          onSaved={reload}
          _existingQuiz={quiz}
          chapterId={content.metadata.chapterId}
        />
      )}
    </main>
  );
}

/** What students get, and a warning if that is not what was set. */
function Settings({
  questionCount,
  requiredCorrectAnswers,
  randomCount,
}: {
  questionCount: number;
  requiredCorrectAnswers: number;
  /** Null if students get all questions in order. */
  randomCount: number | null;
}) {
  const askedCount = Math.min(randomCount ?? questionCount, questionCount);
  return (
    <>
      <p className="text-fg-muted">
        {randomCount === null
          ? "Students get all questions in this order."
          : `Students get ${randomCount} random questions from this pool.`}{" "}
        They need {requiredCorrectAnswers} right{" "}
        {requiredCorrectAnswers === 1 ? "answer" : "answers"} to pass.
      </p>
      {questionCount > 0 &&
        randomCount !== null &&
        randomCount > questionCount && (
          <Alert severity="warning">
            The quiz should ask {randomCount} questions, but the pool has only{" "}
            {questionCount}. Students get all of them.
          </Alert>
        )}
      {questionCount > 0 && requiredCorrectAnswers > askedCount && (
        <Alert severity="warning">
          Students get only {askedCount}{" "}
          {askedCount === 1 ? "question" : "questions"}, so every answer has to
          be right to pass.
        </Alert>
      )}
    </>
  );
}
