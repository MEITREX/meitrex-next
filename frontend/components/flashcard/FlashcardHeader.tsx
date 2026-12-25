import { FlashcardHeaderDeleteFlashcardSetMutation } from "@/__generated__/FlashcardHeaderDeleteFlashcardSetMutation.graphql";
import { FlashcardHeaderFragment$key } from "@/__generated__/FlashcardHeaderFragment.graphql";
import { updaterSetDelete } from "@/src/relay-helpers/common";
import { useConfirmation } from "@/src/useConfirmation";
import { DeleteOutlined, EditOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import { useParams, useRouter } from "@/src/navigation";
import { graphql, useFragment, useMutation } from "react-relay";
import { ContentTags } from "../ContentTags";
import { PageHeader } from "../ui/PageHeader";

export function FlashcardHeader({
  content,
  onEdit,
  onError,
}: {
  content: FlashcardHeaderFragment$key;
  onEdit: () => void;
  onError: (error: unknown) => void;
}) {
  const { courseId, flashcardSetId } = useParams<{
    courseId: string;
    flashcardSetId: string;
  }>();
  const router = useRouter();
  const confirm = useConfirmation();

  const { metadata } = useFragment(
    graphql`
      fragment FlashcardHeaderFragment on Content {
        metadata {
          name
          ...ContentTags
        }
      }
    `,
    content,
  );
  const [deleteSet, isDeleting] =
    useMutation<FlashcardHeaderDeleteFlashcardSetMutation>(graphql`
      mutation FlashcardHeaderDeleteFlashcardSetMutation($id: UUID!) {
        mutateContent(contentId: $id) {
          deleteContent
        }
      }
    `);

  async function handleDelete() {
    const isConfirmed = await confirm({
      title: "Delete this flashcard set?",
      message: "The set is deleted with all its cards. This cannot be undone.",
      confirmText: "Delete",
      severity: "error",
    });
    if (!isConfirmed) return;
    deleteSet({
      variables: { id: flashcardSetId },
      onCompleted: () => router.push(`/courses/${courseId}`),
      onError,
      updater: updaterSetDelete(courseId),
    });
  }

  return (
    <>
      <PageHeader
        title={metadata.name}
        subtitle="Flashcards"
        back={{ href: `/courses/${courseId}`, label: "Course" }}
        actions={
          <>
            <Button
              variant="outlined"
              startIcon={<EditOutlined />}
              onClick={onEdit}
            >
              Edit set
            </Button>
            <Button
              color="error"
              startIcon={<DeleteOutlined />}
              loading={isDeleting}
              loadingPosition="start"
              onClick={handleDelete}
            >
              Delete set
            </Button>
          </>
        }
      />
      <ContentTags metadata={metadata} />
    </>
  );
}
