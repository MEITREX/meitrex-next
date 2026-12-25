import type { QuizModalEditMutation } from "@/__generated__/QuizModalEditMutation.graphql";
import type { QuizModalFragment$key } from "@/__generated__/QuizModalFragment.graphql";
import type {
  QuestionPoolingMode,
  QuizModalMutation,
} from "@/__generated__/QuizModalMutation.graphql";
import {
  Alert,
  Button,
  FormControlLabel,
  Radio,
  RadioGroup,
  TextField,
} from "@mui/material";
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
import { Form, FormSection } from "./Form";
import { errorText } from "@/src/request";
import { AppDialog } from "./ui/AppDialog";

/** Creates a quiz in a chapter, or changes the settings of an existing one. */
export function QuizModal({
  onClose,
  onSaved,
  chapterId,
  isOpen,
  _existingQuiz,
}: {
  onClose: () => void;
  /** Called after an existing quiz was changed, to load it again. */
  onSaved?: () => void;
  isOpen: boolean;
  chapterId: string;
  _existingQuiz: QuizModalFragment$key | null;
}) {
  const quiz = useFragment(
    graphql`
      fragment QuizModalFragment on Quiz {
        assessmentId
        content {
          id
          ... on QuizAssessment {
            assessmentMetadata {
              initialLearningInterval
              skillPoints
              skillTypes
            }
          }
          metadata {
            name
            rewardPoints
            suggestedDate
            tagNames
            chapterId
          }
        }
        requiredCorrectAnswers
        numberOfRandomlySelectedQuestions
        questionPoolingMode
      }
    `,
    _existingQuiz,
  );

  // Numbers are kept as typed, so that the fields can be empty meanwhile.
  const [required, setRequired] = useState(
    String(quiz?.requiredCorrectAnswers ?? 4),
  );
  const [randomCount, setRandomCount] = useState(
    String(quiz?.numberOfRandomlySelectedQuestions ?? 5),
  );
  const [mode, setMode] = useState<QuestionPoolingMode>(
    quiz?.questionPoolingMode ?? "RANDOM",
  );
  const [metadata, setMetadata] = useState<ContentMetadataPayload | null>(null);
  const [assessmentMetadata, setAssessmentMetadata] =
    useState<AssessmentMetadataPayload | null>(null);
  const [error, setError] = useState<string | null>(null);

  const [create, isCreating] = useMutation<QuizModalMutation>(graphql`
    mutation QuizModalMutation(
      $quizInput: CreateQuizInput!
      $assessmentInput: CreateAssessmentInput!
    ) {
      createQuizAssessment(
        assessmentInput: $assessmentInput
        quizInput: $quizInput
      ) {
        id
        ...ContentLinkFragment
      }
    }
  `);
  const [edit, isEditing] = useMutation<QuizModalEditMutation>(graphql`
    mutation QuizModalEditMutation(
      $id: UUID!
      $assessmentInput: UpdateAssessmentInput!
      $questionPoolingMode: QuestionPoolingMode!
      $isRandom: Boolean!
      $randomCount: Int!
      $requiredCorrectAnswers: Int!
    ) {
      mutateContent(contentId: $id) {
        updateAssessment(input: $assessmentInput) {
          id
          ...ContentLinkFragment @dangerously_unaliased_fixme
          metadata {
            name
            rewardPoints
            suggestedDate
            tagNames
          }
        }
      }
      mutateQuiz(assessmentId: $id) {
        setQuestionPoolingMode(questionPoolingMode: $questionPoolingMode) {
          assessmentId
        }
        setNumberOfRandomlySelectedQuestions(
          numberOfRandomlySelectedQuestions: $randomCount
        ) @include(if: $isRandom) {
          assessmentId
        }
        setRequiredCorrectAnswers(
          requiredCorrectAnswers: $requiredCorrectAnswers
        ) {
          assessmentId
        }
      }
    }
  `);

  const requiredCorrectAnswers = parseCount(required);
  const numberOfRandomlySelectedQuestions = parseCount(randomCount);
  const isRandom = mode === "RANDOM";

  function handleSubmit() {
    if (!metadata || !assessmentMetadata || requiredCorrectAnswers === null) {
      return;
    }
    setError(null);
    const onError = (error: Error) => setError(errorText(error));

    if (quiz) {
      edit({
        variables: {
          id: quiz.assessmentId,
          assessmentInput: {
            assessmentMetadata,
            metadata: {
              ...metadata,
              chapterId: quiz.content?.metadata.chapterId ?? chapterId,
            },
          },
          questionPoolingMode: mode,
          isRandom,
          randomCount: numberOfRandomlySelectedQuestions ?? 1,
          requiredCorrectAnswers,
        },
        onCompleted() {
          onSaved?.();
          onClose();
        },
        onError,
      });
      return;
    }

    create({
      variables: {
        quizInput: {
          requiredCorrectAnswers,
          questionPoolingMode: mode,
          numberOfRandomlySelectedQuestions: isRandom
            ? numberOfRandomlySelectedQuestions
            : null,
        },
        assessmentInput: {
          metadata: { ...metadata, type: "QUIZ", chapterId },
          assessmentMetadata,
        },
      },
      updater(store, data) {
        const chapterRecord = store.get(chapterId);
        const quizRecord = data && store.get(data.createQuizAssessment.id);
        if (!chapterRecord || !quizRecord) return;
        chapterRecord.setLinkedRecords(
          [...(chapterRecord.getLinkedRecords("contents") ?? []), quizRecord],
          "contents",
        );
      },
      onCompleted: onClose,
      onError,
    });
  }

  return (
    <AppDialog
      open={isOpen}
      size="md"
      title={quiz ? "Edit quiz" : "Add quiz"}
      onClose={onClose}
      actions={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button
            variant="contained"
            loading={isCreating || isEditing}
            disabled={
              !metadata ||
              !assessmentMetadata ||
              requiredCorrectAnswers === null ||
              (isRandom && numberOfRandomlySelectedQuestions === null)
            }
            onClick={handleSubmit}
          >
            {quiz ? "Save" : "Add"}
          </Button>
        </>
      }
    >
      <Form>
        <ContentMetadataFormSection
          metadata={quiz?.content?.metadata}
          onChange={setMetadata}
          suggestedTags={[]}
        />
        <AssessmentMetadataFormSection
          metadata={quiz?.content?.assessmentMetadata}
          onChange={setAssessmentMetadata}
        />
        <FormSection title="Questions and scoring">
          <RadioGroup
            aria-label="Selection of the questions"
            value={mode}
            onChange={(_, value) => setMode(value as QuestionPoolingMode)}
          >
            <FormControlLabel
              value="RANDOM"
              control={<Radio />}
              label="Random questions, new ones for every attempt"
            />
            <FormControlLabel
              value="ORDERED"
              control={<Radio />}
              label="All questions in their order"
            />
          </RadioGroup>
          {isRandom && (
            <CountField
              label="Number of random questions"
              value={randomCount}
              onChange={setRandomCount}
            />
          )}
          <CountField
            label="Right answers needed to pass"
            value={required}
            onChange={setRequired}
          />
        </FormSection>
      </Form>
      {error && (
        <Alert severity="error" sx={{ mt: 2 }}>
          {error}
        </Alert>
      )}
    </AppDialog>
  );
}

function CountField({
  label,
  value,
  onChange,
}: {
  label: string;
  value: string;
  onChange: (value: string) => void;
}) {
  const isInvalid = parseCount(value) === null;
  return (
    <TextField
      label={label}
      required
      value={value}
      onChange={(event) => onChange(event.target.value)}
      error={isInvalid}
      helperText={isInvalid ? "Enter a whole number from 1." : undefined}
      slotProps={{ htmlInput: { inputMode: "numeric" } }}
      sx={{ width: 280, maxWidth: "100%", mt: 1 }}
    />
  );
}

/** Null unless the text is a whole number from 1. */
function parseCount(text: string): number | null {
  const count = /^\d{1,6}$/.test(text.trim()) ? Number(text) : 0;
  return count > 0 ? count : null;
}
