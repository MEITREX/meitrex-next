import { studentFlashcardsQuery } from "@/__generated__/studentFlashcardsQuery.graphql";
import { ContentTags } from "@/components/ContentTags";
import { PageError } from "@/components/PageError";
import { StudentFlashcardSet } from "@/components/StudentFlashcardSet";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { LockOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import { Link, useParams } from "@/src/navigation";
import { graphql, useLazyLoadQuery } from "react-relay";

export default function StudentFlashcards() {
  const { flashcardSetId, courseId } = useParams<{
    flashcardSetId: string;
    courseId: string;
  }>();

  const { findContentsByIds } = useLazyLoadQuery<studentFlashcardsQuery>(
    graphql`
      query studentFlashcardsQuery($id: UUID!) {
        findContentsByIds(ids: [$id]) {
          id
          isAvailableToBeWorkedOn
          metadata {
            name
            ...ContentTags
          }
          ... on FlashcardSetAssessment {
            flashcardSet {
              assessmentId
              flashcards {
                itemId
                ...StudentFlashcard
              }
            }
          }
        }
      }
    `,
    { id: flashcardSetId },
    // The set may have been locked, and thus empty, when it was loaded before.
    { fetchPolicy: "network-only" },
  );

  const content = findContentsByIds[0];
  if (!content) {
    return (
      <PageError
        title="Flashcards"
        message="This flashcard set does not exist."
      />
    );
  }
  if (!content.flashcardSet) {
    return (
      <PageError
        title={content.metadata.name}
        message="This content is not a flashcard set."
      />
    );
  }

  const { flashcards } = content.flashcardSet;
  const backToCourse = (
    <Button component={Link} href={`/courses/${courseId}`} variant="contained">
      Back to the course
    </Button>
  );

  return (
    <main>
      <PageHeader
        title={content.metadata.name}
        subtitle="Flashcards"
        back={{ href: `/courses/${courseId}`, label: "Course" }}
      />
      <ContentTags metadata={content.metadata} />

      <div className="mt-5">
        {flashcards.length > 0 ? (
          <StudentFlashcardSet
            courseId={courseId}
            flashcards={flashcards.map((flashcard) => ({
              id: flashcard.itemId,
              _flashcard: flashcard,
            }))}
          />
        ) : content.isAvailableToBeWorkedOn ? (
          <EmptyState title="This set has no cards yet" action={backToCourse}>
            Your lecturers have not added any. Please come back later.
          </EmptyState>
        ) : (
          <EmptyState
            title="This set is locked"
            icon={<LockOutlined />}
            action={backToCourse}
          >
            It opens when its chapter has started and you have finished the
            stages before it.
          </EmptyState>
        )}
      </div>
    </main>
  );
}
