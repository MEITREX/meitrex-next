import type { AddFlashcardSetModalFragment$key } from "@/__generated__/AddFlashcardSetModalFragment.graphql";
import type { AddFlashcardSetModalMutation } from "@/__generated__/AddFlashcardSetModalMutation.graphql";
import { Alert, Button } from "@mui/material";
import { useState } from "react";
import { graphql, useFragment, useMutation } from "react-relay";
import {
  AssessmentMetadataFormSection,
  AssessmentMetadataPayload,
} from "./AssessmentMetadataFormSection";
import {
  ContentMetadataFormSection,
  ContentMetadataPayload,
} from "./ContentMetadataFormSection";
import { Form } from "./Form";
import { errorText } from "@/src/request";
import { AppDialog } from "./ui/AppDialog";

/** Creates an empty flashcard set in a chapter. */
export function AddFlashcardSetModal({
  onClose,
  _chapter,
}: {
  onClose: () => void;
  _chapter: AddFlashcardSetModalFragment$key;
}) {
  const [metadata, setMetadata] = useState<ContentMetadataPayload | null>(null);
  const [assessmentMetadata, setAssessmentMetadata] =
    useState<AssessmentMetadataPayload | null>(null);
  const [error, setError] = useState<string | null>(null);

  const chapter = useFragment(
    graphql`
      fragment AddFlashcardSetModalFragment on Chapter {
        id
        __id
      }
    `,
    _chapter,
  );

  const [create, isCreating] = useMutation<AddFlashcardSetModalMutation>(
    graphql`
      mutation AddFlashcardSetModalMutation(
        $assessmentInput: CreateAssessmentInput!
      ) {
        createFlashcardSetAssessment(
          assessmentInput: $assessmentInput
          flashcardSetInput: { flashcards: [] }
        ) {
          __id
          __typename

          ...ContentLinkFragment

          id
          userProgressData {
            nextLearnDate
          }
        }
      }
    `,
  );

  function handleSubmit() {
    if (!metadata || !assessmentMetadata) return;
    setError(null);
    create({
      variables: {
        assessmentInput: {
          metadata: { ...metadata, chapterId: chapter.id, type: "FLASHCARDS" },
          assessmentMetadata,
        },
      },
      updater(store, response) {
        const chapterRecord = store.get(chapter.__id);
        const setId = response?.createFlashcardSetAssessment?.__id;
        const setRecord = setId ? store.get(setId) : null;
        if (!chapterRecord || !setRecord) return;
        chapterRecord.setLinkedRecords(
          [...(chapterRecord.getLinkedRecords("contents") ?? []), setRecord],
          "contents",
        );
      },
      onCompleted: onClose,
      onError: (error) => setError(errorText(error)),
    });
  }

  return (
    <AppDialog
      open
      size="md"
      title="Add flashcard set"
      onClose={onClose}
      actions={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button
            variant="contained"
            disabled={!metadata || !assessmentMetadata}
            loading={isCreating}
            onClick={handleSubmit}
          >
            Save
          </Button>
        </>
      }
    >
      <Form>
        <ContentMetadataFormSection suggestedTags={[]} onChange={setMetadata} />
        <AssessmentMetadataFormSection onChange={setAssessmentMetadata} />
      </Form>
      {error && (
        <Alert severity="error" sx={{ mt: 2 }}>
          {error}
        </Alert>
      )}
    </AppDialog>
  );
}
