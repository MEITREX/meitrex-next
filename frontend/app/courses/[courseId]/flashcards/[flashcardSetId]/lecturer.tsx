import { allSkillsQuery } from "@/__generated__/allSkillsQuery.graphql";
import { lecturerDeleteFlashcardMutation } from "@/__generated__/lecturerDeleteFlashcardMutation.graphql";
import { lecturerEditFlashcardsQuery } from "@/__generated__/lecturerEditFlashcardsQuery.graphql";
import { EditFlashcardSetModal } from "@/components/EditFlashcardSetModal";
import { AllSkillQuery } from "@/components/form-sections/item/allSkillsQuery";
import { EditFlashcard } from "@/components/flashcard/EditFlashcard";
import { FlashcardCard } from "@/components/flashcard/FlashcardCard";
import { FlashcardHeader } from "@/components/flashcard/FlashcardHeader";
import { PageError } from "@/components/PageError";
import { errorText } from "@/src/request";
import { neighbourOfFocused } from "@/components/quiz/neighbourOfFocused";
import { useReload } from "@/components/quiz/useReload";
import { EmptyState } from "@/components/ui/EmptyState";
import { useConfirmation } from "@/src/useConfirmation";
import { Add } from "@mui/icons-material";
import { Alert, Button } from "@mui/material";
import { useParams } from "@/src/navigation";
import { useEffect, useState } from "react";
import {
  graphql,
  useLazyLoadQuery,
  useMutation,
  useQueryLoader,
} from "react-relay";

const RootQuery = graphql`
  query lecturerEditFlashcardsQuery($id: UUID!) {
    contentsByIds(ids: [$id]) {
      id
      metadata {
        name
      }
      ...FlashcardHeaderFragment
      ...EditFlashcardSetModalFragment
      ... on FlashcardSetAssessment {
        flashcardSet {
          assessmentId
          flashcards {
            itemId
            ...EditFlashcardFragment
          }
        }
      }
    }
  }
`;

export default function LecturerFlashcards() {
  const { flashcardSetId, courseId } = useParams<{
    flashcardSetId: string;
    courseId: string;
  }>();
  const confirm = useConfirmation();
  const [error, setError] = useState<unknown>(null);
  const [isEditingSet, setEditingSet] = useState(false);
  /** Item id of the card in the dialog. */
  const [openCard, setOpenCard] = useState<string | "new" | null>(null);

  const data = useLazyLoadQuery<lecturerEditFlashcardsQuery>(
    RootQuery,
    { id: flashcardSetId },
    { fetchPolicy: "store-and-network" },
  );
  const [allSkillsQueryRef, loadAllSkills] =
    useQueryLoader<allSkillsQuery>(AllSkillQuery);
  useEffect(() => {
    loadAllSkills({ courseId });
  }, [courseId, loadAllSkills]);

  const [reload, isReloading] = useReload(
    [
      [RootQuery, { id: flashcardSetId }],
      [AllSkillQuery, { courseId }],
    ],
    setError,
  );

  const [deleteFlashcard, isDeleting] =
    useMutation<lecturerDeleteFlashcardMutation>(graphql`
      mutation lecturerDeleteFlashcardMutation(
        $flashcardId: UUID!
        $assessmentId: UUID!
      ) {
        mutateFlashcardSet(assessmentId: $assessmentId) {
          deleteFlashcard(id: $flashcardId)
        }
      }
    `);

  const content = data.contentsByIds[0];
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

  async function handleDelete(flashcardId: string, title: string) {
    const isConfirmed = await confirm({
      title: `Delete ${title.toLowerCase()}?`,
      message: "This cannot be undone.",
      confirmText: "Delete",
      severity: "error",
    });
    if (!isConfirmed) return;
    const neighbour = neighbourOfFocused();
    deleteFlashcard({
      variables: { flashcardId, assessmentId: flashcardSetId },
      onCompleted() {
        neighbour?.focus();
        reload();
      },
      onError: setError,
    });
  }

  return (
    <main>
      <FlashcardHeader
        content={content}
        onEdit={() => setEditingSet(true)}
        onError={setError}
      />

      <div className="mt-5 flex max-w-3xl flex-col gap-5">
        {error !== null && (
          <Alert severity="error" onClose={() => setError(null)}>
            {errorText(error)}
          </Alert>
        )}
        {flashcards.length === 0 ? (
          <EmptyState title="No cards yet">
            Students can learn with the set as soon as it has a card.
          </EmptyState>
        ) : (
          <ol className="flex flex-col gap-4">
            {flashcards.map((flashcard, i) => {
              const title = `Card ${i + 1}`;
              return (
                <FlashcardCard
                  key={flashcard.itemId}
                  title={title}
                  flashcard={flashcard}
                  isBusy={isDeleting || isReloading}
                  onEdit={() => setOpenCard(flashcard.itemId)}
                  onDelete={() => handleDelete(flashcard.itemId, title)}
                />
              );
            })}
          </ol>
        )}
        <div>
          <Button
            variant="contained"
            startIcon={<Add />}
            onClick={() => setOpenCard("new")}
          >
            Add card
          </Button>
        </div>
      </div>

      {openCard !== null && (
        <EditFlashcard
          flashcard={
            flashcards.find(({ itemId }) => itemId === openCard) ?? null
          }
          assessmentId={flashcardSetId}
          allSkillsQueryRef={allSkillsQueryRef}
          onSaved={reload}
          onClose={() => setOpenCard(null)}
        />
      )}
      {isEditingSet && (
        <EditFlashcardSetModal
          onClose={() => setEditingSet(false)}
          _content={content}
        />
      )}
    </main>
  );
}
