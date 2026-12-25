import type { EditAssignmentDialogMutation } from "@/__generated__/EditAssignmentDialogMutation.graphql";
import {
  AssessmentMetadataFormSection,
  type AssessmentMetadataPayload,
} from "@/components/AssessmentMetadataFormSection";
import {
  ContentMetadataFormSection,
  type ContentMetadataPayload,
} from "@/components/ContentMetadataFormSection";
import { Form, FormSection } from "@/components/Form";
import { AppDialog } from "@/components/ui/AppDialog";
import { Alert, Button, TextField } from "@mui/material";
import { DatePicker } from "@mui/x-date-pickers";
import dayjs, { type Dayjs } from "dayjs";
import { useState } from "react";
import { graphql } from "react-relay";
import { dateLabel, typeName, typeWord } from "./AssignmentInfo";
import { creditsOf } from "./exercises/model";
import { formatCredits } from "./grading/model";
import {
  PassingShareField,
  percentOf,
  shareOf,
} from "./shared/PassingShareField";
import { toRequestError, useRequest } from "@/src/request";

type StoredAssignment = {
  readonly assignmentType: string;
  readonly date?: string | null;
  readonly description?: string | null;
  readonly totalCredits?: number | null;
  readonly requiredPercentage?: number | null;
  readonly exercises?: readonly unknown[] | null;
};

/** Everything but the exercises. Mount it to open it. */
export function EditAssignmentDialog({
  assessmentId,
  chapterId,
  initialMetadata,
  initialAssessmentMetadata,
  assignment,
  onChanged,
  onClose,
}: {
  assessmentId: string;
  chapterId: string;
  initialMetadata: ContentMetadataPayload;
  initialAssessmentMetadata: AssessmentMetadataPayload;
  assignment: StoredAssignment;
  onChanged: () => Promise<void>;
  onClose: () => void;
}) {
  const [metadata, setMetadata] = useState<ContentMetadataPayload | null>(
    initialMetadata,
  );
  const [assessmentMetadata, setAssessmentMetadata] =
    useState<AssessmentMetadataPayload | null>(initialAssessmentMetadata);
  const [percent, setPercent] = useState(
    percentOf(assignment.requiredPercentage ?? 0.5),
  );
  const [date, setDate] = useState<Dayjs | null>(
    assignment.date ? dayjs(assignment.date) : null,
  );
  const [description, setDescription] = useState(assignment.description ?? "");
  const [credits, setCredits] = useState(
    formatCredits(assignment.totalCredits ?? 0),
  );
  const [error, setError] = useState<string>();
  const newShare = shareOf(percent);
  // with exercises the total is their sum
  const hasExercises = !!assignment.exercises?.length;
  const newCredits = hasExercises ? undefined : creditsOf(credits);
  // the server can replace a date, but not remove it
  const isDateMissing = !!assignment.date && !date;
  const isDateValid = !isDateMissing && (!date || date.isValid());
  const isValid =
    !!metadata &&
    !!assessmentMetadata &&
    newShare !== undefined &&
    isDateValid &&
    (hasExercises || newCredits !== undefined);

  const [save, isSaving] = useRequest<EditAssignmentDialogMutation>(graphql`
    mutation EditAssignmentDialogMutation(
      $assessmentId: UUID!
      $assessment: UpdateAssessmentInput!
      $assignment: UpdateAssignmentInput!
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
      updateAssignment(assessmentId: $assessmentId, input: $assignment) {
        requiredPercentage
      }
    }
  `);

  async function submit() {
    if (!isValid) return;
    setError(undefined);
    try {
      await save({
        assessmentId,
        assessment: {
          metadata: { ...metadata, chapterId },
          assessmentMetadata,
        },
        assignment: {
          requiredPercentage: newShare,
          date: date?.toISOString(),
          description: description.trim(),
          totalCredits: newCredits,
        },
      });
      await onChanged();
      onClose();
    } catch (cause) {
      setError(toRequestError(cause).message);
      // one half of the changes can be saved even if the other was refused
      await onChanged();
    }
  }

  return (
    <AppDialog
      open
      title={`Edit ${typeWord(assignment.assignmentType)}`}
      onClose={onClose}
      size="md"
      actions={
        <>
          <Button disabled={isSaving} onClick={onClose}>
            Cancel
          </Button>
          <Button
            variant="contained"
            loading={isSaving}
            disabled={!isValid}
            onClick={submit}
          >
            Save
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
        <FormSection title={typeName(assignment.assignmentType)}>
          <DatePicker
            label={dateLabel(assignment.assignmentType)}
            value={date}
            onChange={setDate}
            slotProps={{
              textField: {
                fullWidth: true,
                error: !isDateValid,
                helperText:
                  isDateMissing && "The date can be changed, but not removed",
              },
            }}
          />
          <TextField
            label="Description"
            value={description}
            onChange={(event) => setDescription(event.target.value)}
            multiline
            minRows={2}
            fullWidth
          />
        </FormSection>
        <AssessmentMetadataFormSection
          metadata={assessmentMetadata}
          onChange={setAssessmentMetadata}
          isRepeatable={false}
        />
        <FormSection
          title="Grading"
          subtitle="After a change, results are worked out again."
        >
          {!hasExercises && (
            <TextField
              label="Total points"
              required
              value={credits}
              onChange={(event) => setCredits(event.target.value)}
              error={newCredits === undefined}
              slotProps={{ htmlInput: { inputMode: "decimal" } }}
            />
          )}
          <PassingShareField value={percent} onChange={setPercent} />
        </FormSection>
      </Form>
    </AppDialog>
  );
}
