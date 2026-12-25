import { studentDueFlashcardsQuery } from "@/__generated__/studentDueFlashcardsQuery.graphql";
import { StudentFlashcardSet } from "@/components/StudentFlashcardSet";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { CheckCircleOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import { Link, useParams } from "@/src/navigation";
import { graphql, useLazyLoadQuery } from "react-relay";

export default function StudentDueFlashcards() {
  const { courseId } = useParams<{ courseId: string }>();

  const { dueFlashcardsByCourseId: flashcards } =
    useLazyLoadQuery<studentDueFlashcardsQuery>(
      graphql`
        query studentDueFlashcardsQuery($courseId: UUID!) {
          dueFlashcardsByCourseId(courseId: $courseId) {
            itemId
            ...StudentFlashcard
          }
        }
      `,
      { courseId },
      // Every learned card changes the list.
      { fetchPolicy: "network-only" },
    );

  return (
    <main>
      <PageHeader
        title="Due flashcards"
        subtitle="Cards of this course to repeat today"
        back={{ href: `/courses/${courseId}`, label: "Course" }}
      />
      {flashcards.length > 0 ? (
        <StudentFlashcardSet
          courseId={courseId}
          flashcards={flashcards.map((flashcard) => ({
            id: flashcard.itemId,
            _flashcard: flashcard,
          }))}
        />
      ) : (
        <EmptyState
          title="No cards to repeat"
          icon={<CheckCircleOutlined />}
          action={
            <Button
              component={Link}
              href={`/courses/${courseId}`}
              variant="contained"
            >
              Back to the course
            </Button>
          }
        >
          Cards you have learned appear here when it is time to repeat them.
        </EmptyState>
      )}
    </main>
  );
}
