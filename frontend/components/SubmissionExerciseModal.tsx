import type { SubmissionExerciseModalCreateMutation } from "@/__generated__/SubmissionExerciseModalCreateMutation.graphql";
import type { SubmissionExerciseModalEditMutation } from "@/__generated__/SubmissionExerciseModalEditMutation.graphql";
import { AppDialog } from "@/components/ui/AppDialog";
import { Alert, Button } from "@mui/material";
import { DateTimePicker } from "@mui/x-date-pickers";
import dayjs, { type Dayjs } from "dayjs";
import { useState } from "react";
import { graphql } from "react-relay";
import {
  AssessmentMetadataFormSection,
  type AssessmentMetadataPayload,
} from "./AssessmentMetadataFormSection";
import { addContentToChapter } from "./assignment/shared/addContentToChapter";
import { MissingHint } from "./assignment/shared/MissingHint";
import { newContentMetadata } from "./assignment/shared/newContent";
import { toRequestError, useRequest } from "@/src/request";
import {
  ContentMetadataFormSection,
  type ContentMetadataPayload,
} from "./ContentMetadataFormSection";
import { Form, FormSection } from "./Form";

type ExistingSubmission = {
  id: string;
  metadata: ContentMetadataPayload;
  assessmentMetadata: AssessmentMetadataPayload;
  endDate: string;
};

type Props = {
  onClose: () => void;
  isOpen: boolean;
  chapterId: string;
  /** Null to create a new exercise. */
  _existingSubmission: ExistingSubmission | null;
  /** No longer needed: the server keeps the tasks. */
  tasks?: unknown;
};

/** Creates an exercise for which students hand in files, or edits it. */
export function SubmissionExerciseModal({ isOpen, ...props }: Props) {
  // mounted on opening, so that it never shows what was typed before
  return isOpen ? <SubmissionExerciseDialog {...props} /> : null;
}

function SubmissionExerciseDialog({
  onClose,
  chapterId,
  _existingSubmission: existing,
}: Omit<Props, "isOpen" | "tasks">) {
  const [metadata, setMetadata] = useState<ContentMetadataPayload | null>(
    existing?.metadata ?? newContentMetadata(),
  );
  const [assessmentMetadata, setAssessmentMetadata] =
    useState<AssessmentMetadataPayload | null>(
      existing?.assessmentMetadata ?? null,
    );
  const [deadline, setDeadline] = useState<Dayjs | null>(
    existing ? dayjs(existing.endDate) : null,
  );
  const [error, setError] = useState<string>();

  const [create, isCreating] =
    useRequest<SubmissionExerciseModalCreateMutation>(graphql`
      mutation SubmissionExerciseModalCreateMutation(
        $submissionExerciseInput: InputSubmissionExercise!
        $assessmentInput: CreateAssessmentInput!
      ) {
        createSubmissionAssessment(
          assessmentInput: $assessmentInput
          submissionExerciseInput: $submissionExerciseInput
        ) {
          id
          __typename
          metadata {
            name
          }
          ...ContentLinkFragment
        }
      }
    `);
  const [edit, isEditing] = useRequest<SubmissionExerciseModalEditMutation>(
    graphql`
      mutation SubmissionExerciseModalEditMutation(
        $assessmentId: UUID!
        $assessment: UpdateAssessmentInput!
        $exercise: InputSubmissionExercise!
      ) {
        mutateContent(contentId: $assessmentId) {
          updateAssessment(input: $assessment) {
            id
            metadata {
              name
              suggestedDate
              rewardPoints
              chapterId
              tagNames
            }
            assessmentMetadata {
              skillPoints
              skillTypes
              initialLearningInterval
            }
          }
        }
        mutateSubmission(assessmentId: $assessmentId) {
          mutateSubmission(assessmentId: $assessmentId, input: $exercise) {
            endDate
          }
        }
      }
    `,
  );
  const isSaving = isCreating || isEditing;
  const missing = [
    !metadata && "a name and a suggested date",
    !deadline?.isValid() && "the due date",
    !assessmentMetadata && "the skill type",
  ];

  async function submit() {
    if (!metadata || !assessmentMetadata || !deadline?.isValid()) return;
    const endDate = deadline.toISOString();
    setError(undefined);
    try {
      if (existing) {
        await edit(
          {
            assessmentId: existing.id,
            assessment: {
              metadata: { ...metadata, chapterId },
              assessmentMetadata,
            },
            exercise: { endDate },
          },
          (store) =>
            store
              .getRoot()
              .getLinkedRecord("submissionExerciseForLecturer", {
                assessmentId: existing.id,
              })
              ?.setValue(endDate, "endDate"),
        );
      } else {
        await create(
          {
            submissionExerciseInput: { endDate, tasks: [] },
            assessmentInput: {
              metadata: { ...metadata, type: "SUBMISSION", chapterId },
              assessmentMetadata,
            },
          },
          (store, data) =>
            addContentToChapter(
              store,
              chapterId,
              data?.createSubmissionAssessment.id,
            ),
        );
      }
      onClose();
    } catch (cause) {
      setError(toRequestError(cause).message);
    }
  }

  return (
    <AppDialog
      open
      size="md"
      title={existing ? "Edit submission" : "Add submission"}
      onClose={onClose}
      actions={
        <>
          <Button disabled={isSaving} onClick={onClose}>
            Cancel
          </Button>
          <Button
            variant="contained"
            loading={isSaving}
            disabled={missing.some((name) => name !== false)}
            onClick={submit}
          >
            {existing ? "Save" : "Add"}
          </Button>
        </>
      }
    >
      {error && <Alert severity="error">{error}</Alert>}
      <Form>
        <ContentMetadataFormSection
          metadata={metadata}
          onChange={setMetadata}
          suggestedTags={[]}
        />
        <FormSection
          title="Due date"
          subtitle="Students can hand in and change files until then."
        >
          <DateTimePicker
            label="Due date"
            ampm={false}
            value={deadline}
            onChange={setDeadline}
            // the time that is set when only a day is chosen
            referenceDate={dayjs().hour(23).minute(59).second(0).millisecond(0)}
            slotProps={{ textField: { required: true, fullWidth: true } }}
          />
        </FormSection>
        <AssessmentMetadataFormSection
          metadata={assessmentMetadata}
          onChange={setAssessmentMetadata}
        />
      </Form>
      <MissingHint missing={missing} />
    </AppDialog>
  );
}
