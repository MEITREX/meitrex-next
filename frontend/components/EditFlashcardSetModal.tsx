import type { EditFlashcardSetModalFragment$key } from "@/__generated__/EditFlashcardSetModalFragment.graphql";
import type { EditFlashcardSetModalMutation } from "@/__generated__/EditFlashcardSetModalMutation.graphql";
import {
  AssessmentMetadataFormSection,
  AssessmentMetadataPayload,
} from "@/components/AssessmentMetadataFormSection";
import {
  ContentMetadataFormSection,
  ContentMetadataPayload,
} from "@/components/ContentMetadataFormSection";
import { Form } from "@/components/Form";
import { errorText } from "@/src/request";
import { AppDialog } from "@/components/ui/AppDialog";
import { Alert, Button } from "@mui/material";
import { useState } from "react";
import { graphql, useFragment, useMutation } from "react-relay";

/** Changes name, dates, tags and skill points of a flashcard set. */
export function EditFlashcardSetModal({
  onClose,
  _content,
}: {
  onClose: () => void;
  _content: EditFlashcardSetModalFragment$key;
}) {
  const content = useFragment(
    graphql`
      fragment EditFlashcardSetModalFragment on Content {
        id
        metadata {
          name
          suggestedDate
          rewardPoints
          tagNames
          chapterId
        }
        ... on Assessment {
          assessmentMetadata {
            skillTypes
            skillPoints
            initialLearningInterval
          }
        }
      }
    `,
    _content,
  );
  const [update, isUpdating] = useMutation<EditFlashcardSetModalMutation>(
    graphql`
      mutation EditFlashcardSetModalMutation(
        $assessment: UpdateAssessmentInput!
        $contentId: UUID!
      ) {
        mutateContent(contentId: $contentId) {
          updateAssessment(input: $assessment) {
            id
            ...EditFlashcardSetModalFragment
          }
        }
      }
    `,
  );

  const [metadata, setMetadata] = useState<ContentMetadataPayload | null>(null);
  const [assessmentMetadata, setAssessmentMetadata] =
    useState<AssessmentMetadataPayload | null>(null);
  const [error, setError] = useState<string | null>(null);

  function handleSubmit() {
    if (!metadata || !assessmentMetadata) return;
    setError(null);
    update({
      variables: {
        contentId: content.id,
        assessment: {
          metadata: { ...metadata, chapterId: content.metadata.chapterId },
          assessmentMetadata,
        },
      },
      onCompleted: onClose,
      onError: (error) => setError(errorText(error)),
    });
  }

  return (
    <AppDialog
      open
      size="md"
      title="Edit flashcard set"
      onClose={onClose}
      actions={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button
            variant="contained"
            disabled={!metadata || !assessmentMetadata}
            loading={isUpdating}
            onClick={handleSubmit}
          >
            Save
          </Button>
        </>
      }
    >
      <Form>
        <ContentMetadataFormSection
          suggestedTags={[]}
          metadata={content.metadata}
          onChange={setMetadata}
        />
        <AssessmentMetadataFormSection
          metadata={content.assessmentMetadata}
          onChange={setAssessmentMetadata}
        />
      </Form>
      {error && (
        <Alert severity="error" sx={{ mt: 2 }}>
          {error}
        </Alert>
      )}
    </AppDialog>
  );
}
