import type { AddUMLAssignmentModalCreateMutation } from "@/__generated__/AddUMLAssignmentModalCreateMutation.graphql";
import type { AddUMLAssignmentModalUpdateMutation } from "@/__generated__/AddUMLAssignmentModalUpdateMutation.graphql";
import {
  AssessmentMetadataFormSection,
  type AssessmentMetadataPayload,
} from "@/components/AssessmentMetadataFormSection";
import {
  ContentMetadataFormSection,
  type ContentMetadataPayload,
} from "@/components/ContentMetadataFormSection";
import { Form, FormSection } from "@/components/Form";
import ContentViewer from "@/components/forum/richTextEditor/ContentViewer";
import TextEditor from "@/components/forum/richTextEditor/TextEditor";
import { Diagram } from "@/components/hylimo/Diagram";
import { AppDialog } from "@/components/ui/AppDialog";
import {
  Alert,
  Button,
  Checkbox,
  FormControlLabel,
  TextField,
} from "@mui/material";
import { useParams } from "@/src/navigation";
import { useState } from "react";
import { graphql } from "react-relay";
import { addContentToChapter } from "../assignment/shared/addContentToChapter";
import { MissingHint } from "../assignment/shared/MissingHint";
import { newContentMetadata } from "../assignment/shared/newContent";
import {
  PassingShareField,
  percentOf,
  shareOf,
} from "../assignment/shared/PassingShareField";
import { toRequestError, useRequest } from "@/src/request";
import { wholeNumberOf } from "../submissions/model";
import { START_DIAGRAM } from "./model";

type InitialData = {
  description: string;
  gradingRules: string;
  diagramCode: string;
  totalPoints: number;
  requiredPercentage: number;
  showSolution: boolean;
  metadata: ContentMetadataPayload;
  assessmentMetadata: AssessmentMetadataPayload;
};

type Props = {
  open: boolean;
  onClose: () => void;
  /** Called after an existing exercise was changed. */
  onUpdated?: () => void;
  chapterId?: string;
  /** Left out to create a new exercise. */
  assessmentId?: string;
  initialData?: InitialData;
};

/** Creates a UML exercise, or edits it. */
export function AddUMLAssignmentModal({ open, ...props }: Props) {
  // mounted on opening, so that it never shows what was typed before
  return open ? <UmlExerciseDialog {...props} /> : null;
}

function UmlExerciseDialog({
  onClose,
  onUpdated,
  chapterId,
  assessmentId,
  initialData,
}: Omit<Props, "open">) {
  const { courseId } = useParams<{ courseId: string }>();
  const [metadata, setMetadata] = useState<ContentMetadataPayload | null>(
    () => initialData?.metadata ?? newContentMetadata(),
  );
  const [assessmentMetadata, setAssessmentMetadata] =
    useState<AssessmentMetadataPayload | null>(
      initialData?.assessmentMetadata ?? {
        skillPoints: 50,
        skillTypes: [],
        initialLearningInterval: 1,
      },
    );
  const [description, setDescription] = useState(
    initialData?.description ?? "",
  );
  const [gradingRules, setGradingRules] = useState(
    initialData?.gradingRules ?? "",
  );
  const [diagramCode, setDiagramCode] = useState(
    initialData?.diagramCode || START_DIAGRAM,
  );
  const [points, setPoints] = useState(String(initialData?.totalPoints ?? 100));
  const [percent, setPercent] = useState(
    percentOf(initialData?.requiredPercentage ?? 0.5),
  );
  const [showSolution, setShowSolution] = useState(
    initialData?.showSolution ?? true,
  );
  const [isSaving, setSaving] = useState(false);
  const [problem, setProblem] = useState<{ title: string; message: string }>();

  const [create] = useRequest<AddUMLAssignmentModalCreateMutation>(graphql`
    mutation AddUMLAssignmentModalCreateMutation(
      $assessmentInput: CreateAssessmentInput!
      $createUmlExerciseInput: CreateUmlExerciseInput!
    ) {
      createUMLAssessment(
        assessmentInput: $assessmentInput
        createUmlExerciseInput: $createUmlExerciseInput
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
  const [update] = useRequest<AddUMLAssignmentModalUpdateMutation>(graphql`
    mutation AddUMLAssignmentModalUpdateMutation(
      $assessmentId: UUID!
      $assessment: UpdateAssessmentInput!
      $umlExercise: UpdateUmlExerciseInput!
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
      mutateUmlExercise(assessmentId: $assessmentId) {
        updateUmlExercise(input: $umlExercise) {
          id
          description
          gradingRules
          totalPoints
          requiredPercentage
          showSolution
          tutorSolution {
            diagramCode
          }
        }
      }
    }
  `);

  const totalPoints = wholeNumberOf(points) || undefined;
  const requiredPercentage = shareOf(percent);
  // empty paragraphs are no description
  const hasDescription =
    description.replace(/<[^>]*>|&nbsp;/g, "").trim() !== "";
  const missing = [
    !metadata && "a name and a suggested date",
    !assessmentMetadata && "the skill type",
    !hasDescription && "a description",
    totalPoints === undefined && "the points",
    requiredPercentage === undefined && "the share needed to pass",
    !diagramCode.trim() && "a solution",
  ];

  async function submit() {
    if (
      !metadata ||
      !assessmentMetadata ||
      !chapterId ||
      totalPoints === undefined ||
      requiredPercentage === undefined
    ) {
      return;
    }
    setSaving(true);
    setProblem(undefined);
    try {
      const { getSemanticModel } =
        await import("@/components/hylimo/semanticModelGenerator");
      let semanticModel: string;
      try {
        semanticModel = JSON.stringify(await getSemanticModel(diagramCode));
      } catch (error) {
        setProblem({
          title: "Not saved, because the solution has a mistake",
          message: (error as Error).message,
        });
        return;
      }

      const exercise = {
        description,
        gradingRules,
        requiredPercentage,
        showSolution,
        totalPoints,
        tutorSolution: { diagramCode, semanticModel },
      };
      if (assessmentId) {
        await update({
          assessmentId,
          assessment: {
            metadata: { ...metadata, chapterId },
            assessmentMetadata,
          },
          umlExercise: exercise,
        });
        onUpdated?.();
      } else {
        await create(
          {
            assessmentInput: {
              metadata: { ...metadata, type: "UML_EXERCISE", chapterId },
              assessmentMetadata,
            },
            createUmlExerciseInput: { courseId, ...exercise },
          },
          (store, data) =>
            addContentToChapter(store, chapterId, data?.createUMLAssessment.id),
        );
      }
      onClose();
    } catch (error) {
      setProblem({
        title: "Not saved",
        message: toRequestError(error).message,
      });
    } finally {
      setSaving(false);
    }
  }

  return (
    <AppDialog
      open
      size="lg"
      title={assessmentId ? "Edit UML exercise" : "Add UML exercise"}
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
            {assessmentId ? "Save" : "Add"}
          </Button>
        </>
      }
    >
      <Form>
        <ContentMetadataFormSection
          metadata={metadata}
          onChange={setMetadata}
          suggestedTags={[]}
        />
        <AssessmentMetadataFormSection
          metadata={assessmentMetadata}
          onChange={setAssessmentMetadata}
        />
        <FormSection
          title="Grading"
          subtitle="The rules are used by the automatic evaluation. Only tutors see them."
        >
          <TextField
            label="Points"
            required
            value={points}
            onChange={(event) => setPoints(event.target.value)}
            error={points.trim() !== "" && totalPoints === undefined}
            helperText="Whole points, at least 1"
            slotProps={{ htmlInput: { inputMode: "numeric" } }}
          />
          <PassingShareField value={percent} onChange={setPercent} />
          <TextField
            label="Grading rules"
            value={gradingRules}
            onChange={(event) => setGradingRules(event.target.value)}
            multiline
            minRows={3}
            fullWidth
            helperText="What matters, and what costs points"
          />
          <FormControlLabel
            label="Show the solution to students after they have submitted"
            control={
              <Checkbox
                checked={showSolution}
                onChange={(_, isChecked) => setShowSolution(isChecked)}
              />
            }
          />
        </FormSection>
      </Form>

      <section className="mt-6">
        <h3 className="mb-2 text-base font-medium">Description</h3>
        <TextEditor
          initialContent={description}
          onContentChange={setDescription}
        />
      </section>
      <section className="mt-6">
        <Diagram
          title="Solution"
          value={diagramCode}
          onChange={(code) => {
            setDiagramCode(code);
            setProblem(undefined);
          }}
          info={<ContentViewer htmlContent={description} />}
        />
      </section>

      <div className="mt-4" aria-live="polite">
        {problem && (
          <Alert severity="error">
            <p className="font-medium">{problem.title}</p>
            <p className="whitespace-pre-line wrap-anywhere">
              {problem.message}
            </p>
          </Alert>
        )}
      </div>
      <MissingHint missing={missing} />
    </AppDialog>
  );
}
