import type { CreateAssignmentDialogMutation } from "@/__generated__/CreateAssignmentDialogMutation.graphql";
import {
  AssessmentMetadataFormSection,
  type AssessmentMetadataPayload,
} from "@/components/AssessmentMetadataFormSection";
import {
  ContentMetadataFormSection,
  type ContentMetadataPayload,
} from "@/components/ContentMetadataFormSection";
import { Form, FormSection } from "@/components/Form";
import type { CreateItem } from "@/components/form-sections/item/ItemFormSection";
import { AppDialog } from "@/components/ui/AppDialog";
import { Add } from "@mui/icons-material";
import { Alert, Button, MenuItem, TextField } from "@mui/material";
import { DatePicker } from "@mui/x-date-pickers";
import type { Dayjs } from "dayjs";
import { useParams } from "@/src/navigation";
import { useState } from "react";
import { graphql } from "react-relay";
import { ExerciseDialog } from "./exercises/ExerciseDialog";
import { ExerciseList } from "./exercises/ExerciseList";
import {
  creditsOf,
  emptyExercise,
  type ExerciseDraft,
  exerciseCredits,
  moved,
  toExerciseInput,
} from "./exercises/model";
import { PartSkills } from "./exercises/PartSkills";
import { dateLabel } from "./AssignmentInfo";
import { creditsText } from "./grading/model";
import { addContentToChapter } from "./shared/addContentToChapter";
import { MissingHint } from "./shared/MissingHint";
import { newContentMetadata } from "./shared/newContent";
import { PassingShareField, shareOf } from "./shared/PassingShareField";
import { toRequestError, useRequest } from "@/src/request";

/** Graded by hand. Programming exercises have their own dialog. */
type ManualType = "EXERCISE_SHEET" | "PHYSICAL_TEST";

/** Creates an exercise sheet or a test on paper. Mount it to open it. */
export function CreateAssignmentDialog({
  chapterId,
  onClose,
}: {
  chapterId: string;
  onClose: () => void;
}) {
  const { courseId } = useParams<{ courseId: string }>();
  const [metadata, setMetadata] = useState<ContentMetadataPayload | null>(
    newContentMetadata,
  );
  const [assessmentMetadata, setAssessmentMetadata] =
    useState<AssessmentMetadataPayload | null>(null);
  const [type, setType] = useState<ManualType>("EXERCISE_SHEET");
  const [date, setDate] = useState<Dayjs | null>(null);
  const [description, setDescription] = useState("");
  const [percent, setPercent] = useState("50");
  const [exercises, setExercises] = useState<ExerciseDraft[]>([]);
  const [credits, setCredits] = useState("");
  const [skills, setSkills] = useState<CreateItem>({
    associatedBloomLevels: [],
    associatedSkills: [],
  });
  const [editing, setEditing] = useState<{
    draft: ExerciseDraft;
    index: number;
  }>();
  const [error, setError] = useState<string>();

  const [create, isCreating] = useRequest<CreateAssignmentDialogMutation>(
    graphql`
      mutation CreateAssignmentDialogMutation(
        $assessmentInput: CreateAssessmentInput!
        $assignmentInput: CreateAssignmentInput!
      ) {
        createAssignmentAssessment(
          assessmentInput: $assessmentInput
          assignmentInput: $assignmentInput
        ) {
          id
          __typename
          metadata {
            name
          }
          assignment {
            assignmentType
          }
          ...ContentLinkFragment
        }
      }
    `,
  );

  const requiredPercentage = shareOf(percent);
  const hasExercises = exercises.length > 0;
  const totalCredits = hasExercises
    ? exercises.reduce((sum, draft) => sum + (exerciseCredits(draft) ?? 0), 0)
    : creditsOf(credits);
  const hasSkills =
    skills.associatedSkills.length > 0 ||
    skills.associatedBloomLevels.length > 0;

  const missing = [
    !metadata && "a name and a suggested date",
    requiredPercentage === undefined && "the share needed to pass",
    !assessmentMetadata && "the skill type",
    totalCredits === undefined && "the points",
  ];

  async function submit() {
    if (!metadata || !assessmentMetadata) return;
    setError(undefined);
    try {
      await create(
        {
          assessmentInput: {
            metadata: { ...metadata, type: "ASSIGNMENT", chapterId },
            assessmentMetadata,
            // the skills of exercises come with the exercises
            items: !hasExercises && hasSkills ? [skills] : undefined,
          },
          assignmentInput: {
            assignmentType: type,
            date: date?.isValid() ? date.toISOString() : null,
            description: description.trim() || null,
            requiredPercentage,
            // left out with exercises: the server adds them up
            totalCredits: hasExercises ? undefined : totalCredits,
            exercises: exercises.map(toExerciseInput),
          },
        },
        (store, data) =>
          addContentToChapter(
            store,
            chapterId,
            data?.createAssignmentAssessment.id,
          ),
      );
      onClose();
    } catch (cause) {
      setError(toRequestError(cause).message);
    }
  }

  return (
    <>
      <AppDialog
        open
        title="Add exercise sheet or test"
        onClose={onClose}
        size="md"
        actions={
          <>
            <Button disabled={isCreating} onClick={onClose}>
              Cancel
            </Button>
            <Button
              variant="contained"
              loading={isCreating}
              disabled={missing.some((name) => name !== false)}
              onClick={submit}
            >
              Add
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
            title="Exercise sheet or test"
            subtitle="Students work on paper or hand in elsewhere. Tutors enter the points here."
          >
            <TextField
              select
              label="Type"
              value={type}
              onChange={(event) => setType(event.target.value as ManualType)}
              fullWidth
            >
              <MenuItem value="EXERCISE_SHEET">Exercise sheet</MenuItem>
              <MenuItem value="PHYSICAL_TEST">Test on paper</MenuItem>
            </TextField>
            <DatePicker
              label={dateLabel(type)}
              value={date}
              onChange={setDate}
              slotProps={{
                textField: { fullWidth: true },
                field: { clearable: true },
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
            <PassingShareField value={percent} onChange={setPercent} />
          </FormSection>
          <AssessmentMetadataFormSection
            metadata={assessmentMetadata}
            onChange={setAssessmentMetadata}
            isRepeatable={false}
          />
          <FormSection
            title="Exercises"
            subtitle="Each gets its own column in the grading table."
          >
            <div className="w-full">
              <ExerciseList
                exercises={exercises}
                actions={{
                  onEdit: (index) =>
                    setEditing({ draft: exercises[index], index }),
                  onMove: (from, to) =>
                    setExercises((old) => moved(old, from, to)),
                  onDelete: (index) =>
                    setExercises((old) => old.filter((_, i) => i !== index)),
                }}
              />
            </div>
            <Button
              variant="outlined"
              startIcon={<Add />}
              onClick={() =>
                setEditing({
                  draft: emptyExercise(),
                  index: exercises.length,
                })
              }
            >
              Add exercise
            </Button>
            {hasExercises ? (
              <p>{creditsText(totalCredits ?? 0)} in total</p>
            ) : (
              <TextField
                label="Total points"
                required
                value={credits}
                onChange={(event) => setCredits(event.target.value)}
                error={credits.trim() !== "" && totalCredits === undefined}
                helperText="Without exercises, it is graded as a whole"
                slotProps={{ htmlInput: { inputMode: "decimal" } }}
              />
            )}
          </FormSection>
          {!hasExercises && (
            <PartSkills
              courseId={courseId}
              skills={skills}
              onChange={setSkills}
              isInForm
            />
          )}
        </Form>
        <MissingHint missing={missing} />
      </AppDialog>

      {editing && (
        <ExerciseDialog
          courseId={courseId}
          initial={editing.draft}
          index={editing.index}
          isNew={editing.index === exercises.length}
          onSave={(draft) =>
            setExercises((old) =>
              editing.index < old.length
                ? old.map((exercise, index) =>
                    index === editing.index ? draft : exercise,
                  )
                : [...old, draft],
            )
          }
          onClose={() => setEditing(undefined)}
        />
      )}
    </>
  );
}
