import type { EditExerciseContentMutation } from "@/__generated__/EditExerciseContentMutation.graphql";
import type {
  EditExerciseFragment$data,
  EditExerciseFragment$key,
} from "@/__generated__/EditExerciseFragment.graphql";
import type { EditExerciseQuery } from "@/__generated__/EditExerciseQuery.graphql";
import type { EditExerciseRequirementMutation } from "@/__generated__/EditExerciseRequirementMutation.graphql";
import {
  AssessmentMetadataFormSection,
  type AssessmentMetadataPayload,
} from "@/components/AssessmentMetadataFormSection";
import { PartSkills } from "@/components/assignment/exercises/PartSkills";
import {
  ContentMetadataFormSection,
  type ContentMetadataPayload,
} from "@/components/ContentMetadataFormSection";
import { Form, FormSection } from "@/components/Form";
import { PageError } from "@/components/PageError";
import { PageHeader } from "@/components/ui/PageHeader";
import { Alert } from "@mui/material";
import dayjs from "dayjs";
import { useRouter } from "@/src/navigation";
import { useState } from "react";
import { graphql, useFragment, useLazyLoadQuery } from "react-relay";
import { errorText, useRequest } from "@/src/request";
import { useIsCourseAdmin } from "../useIsCourseAdmin";
import { usePublicSettings } from "@/src/publicSettings";
import { BuildSections, PhaseEditor } from "./BuildSections";
import { NO_SKILLS, toItem, toSkillInputs } from "./items";
import {
  CreditsField,
  isPercentage,
  RequiredPercentageField,
} from "./PointsFields";
import { RulesSections } from "./RulesSections";
import { FORM_PAGE, SaveBar } from "./SaveBar";
import {
  type BuildSettings,
  changedBuild,
  changedRules,
  isPositive,
  problemWithBuild,
  problemWithRules,
  type Rules,
  toNumber,
} from "./settings";
import { StatementEditor } from "./StatementEditor";
import { useSaveExercise } from "./useSaveExercise";

type Exercise = NonNullable<
  NonNullable<EditExerciseFragment$data["assignment"]>["programmingExercise"]
>;

const formFragment = graphql`
  fragment EditExerciseFragment on AssignmentAssessment {
    id
    metadata {
      name
      chapterId
      suggestedDate
      rewardPoints
      tagNames
    }
    assessmentMetadata {
      skillPoints
      skillTypes
      initialLearningInterval
    }
    items {
      id
      associatedBloomLevels
      associatedSkills {
        id
        skillName
        skillCategory
        isCustomSkill
      }
    }
    assignment {
      requiredPercentage
      programmingExercise {
        problemStatement
        totalCredits
        releaseDate
        dueDate
        scoring
        policy {
          kind
          limit
          penalty
        }
        localClone
        setup {
          buildImage
          buildPhases {
            name
            script
            resultPaths
            studentLog
            studentMessage
          }
          assignmentPaths
          hiddenTests
          network
          timeoutSeconds
          cpuMillis
          memoryMb
          eduide
          eduideTemplate
        }
      }
    }
  }
`;

const NOT_FOUND = "There is no programming exercise here.";

/** Page that changes everything about an exercise except tests and code. */
export function EditExercise({
  courseId,
  assessmentId,
}: {
  courseId: string;
  assessmentId: string;
}) {
  const isAdmin = useIsCourseAdmin(courseId);
  const { contentsByIds } = useLazyLoadQuery<EditExerciseQuery>(
    graphql`
      query EditExerciseQuery($id: UUID!) {
        contentsByIds(ids: [$id]) {
          __typename
          id
          ... on AssignmentAssessment {
            ...EditExerciseFragment @alias(as: "form")
          }
        }
      }
    `,
    { id: assessmentId },
    // A form must not start with old values.
    { fetchPolicy: "network-only" },
  );

  if (!isAdmin) {
    return (
      <PageError
        title="Edit exercise"
        message="Only administrators of the course can change exercises."
      />
    );
  }
  const _content = contentsByIds[0]?.form;
  return _content ? (
    <EditForm courseId={courseId} _content={_content} />
  ) : (
    <PageError title="Edit exercise" message={NOT_FOUND} />
  );
}

function EditForm({
  courseId,
  _content,
}: {
  courseId: string;
  _content: EditExerciseFragment$key;
}) {
  const content = useFragment(formFragment, _content);
  return content.assignment?.programmingExercise?.setup ? (
    <Fields courseId={courseId} content={content} />
  ) : (
    <PageError title="Edit exercise" message={NOT_FOUND} />
  );
}

function Fields({
  courseId,
  content,
}: {
  courseId: string;
  content: EditExerciseFragment$data;
}) {
  const router = useRouter();
  const { isOn } = usePublicSettings(courseId);
  const ideAvailable = isOn("programming.ide.available");
  const exercise = content.assignment!.programmingExercise!;

  // What the page started with, to save only what was changed.
  const [before] = useState(() => ({
    rules: rulesOf(exercise),
    build: buildOf(exercise),
    credits: String(exercise.totalCredits),
    percentage: String(
      Math.round((content.assignment!.requiredPercentage ?? 0.5) * 10_000) /
        100,
    ),
    // The page has fields for one item, which is what it creates.
    skills: content.items[0] ? toItem(content.items[0]) : NO_SKILLS,
  }));
  const hasSkillFields = content.items.length <= 1;

  const [metadata, setMetadata] = useState<ContentMetadataPayload | null>(
    content.metadata,
  );
  const [assessmentMetadata, setAssessmentMetadata] =
    useState<AssessmentMetadataPayload | null>(content.assessmentMetadata);
  const [skills, setSkills] = useState(before.skills);
  const [credits, setCredits] = useState(before.credits);
  const [percentage, setPercentage] = useState(before.percentage);
  const [rules, setRules] = useState(before.rules);
  const [build, setBuild] = useState(before.build);
  const [error, setError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);

  const save = useSaveExercise();
  const [saveRequirement] = useRequest<EditExerciseRequirementMutation>(graphql`
    mutation EditExerciseRequirementMutation(
      $assessmentId: UUID!
      $input: UpdateAssignmentInput!
    ) {
      updateAssignment(assessmentId: $assessmentId, input: $input) {
        requiredPercentage
      }
    }
  `);
  const [saveContent] = useRequest<EditExerciseContentMutation>(graphql`
    mutation EditExerciseContentMutation(
      $contentId: UUID!
      $input: UpdateAssessmentInput!
    ) {
      mutateContent(contentId: $contentId) {
        updateAssessment(input: $input) {
          __typename
          id
          metadata {
            name
            suggestedDate
            rewardPoints
            tagNames
          }
          assessmentMetadata {
            skillPoints
            skillTypes
            initialLearningInterval
          }
          items {
            id
            associatedBloomLevels
            associatedSkills {
              id
              skillName
              skillCategory
              isCustomSkill
            }
          }
        }
      }
    }
  `);

  const problem = !metadata
    ? "Enter name and suggested date."
    : !assessmentMetadata
      ? "Choose a skill type."
      : !isPositive(credits)
        ? "Enter the points."
        : !isPercentage(percentage)
          ? "Enter what is needed to pass."
          : (problemWithRules(rules, ideAvailable) ?? problemWithBuild(build));

  const hasNewCredits = toNumber(credits) !== toNumber(before.credits);

  const pageHref = `/courses/${courseId}/assignment/${content.id}`;

  async function submit() {
    if (problem || !metadata || !assessmentMetadata) return;
    setError(null);
    setIsSaving(true);
    try {
      const input = {
        ...changedRules(before.rules, rules),
        ...changedBuild(before.build, build),
        ...(hasNewCredits && { totalCredits: toNumber(credits) }),
      };
      if (Object.keys(input).length > 0) {
        await save({ assessmentId: content.id, input });
      }
      if (percentage !== before.percentage) {
        await saveRequirement({
          assessmentId: content.id,
          input: { requiredPercentage: toNumber(percentage) / 100 },
        });
      }
      await saveContent({
        contentId: content.id,
        input: {
          metadata: { ...metadata, chapterId: content.metadata.chapterId },
          assessmentMetadata,
          // Left out, the items stay as they are.
          items:
            hasSkillFields && skills !== before.skills
              ? [
                  {
                    id: content.items[0]?.id,
                    associatedBloomLevels: skills.associatedBloomLevels,
                    associatedSkills: toSkillInputs(skills),
                  },
                ]
              : undefined,
        },
      });
      router.push(pageHref);
    } catch (failure) {
      setError(errorText(failure));
      setIsSaving(false);
    }
  }

  return (
    <main className={FORM_PAGE}>
      <PageHeader
        title="Edit exercise"
        subtitle={content.metadata.name}
        back={{ href: pageHref, label: content.metadata.name }}
      />
      <div className="flex flex-col gap-4">
        <Form>
          <ContentMetadataFormSection
            metadata={content.metadata}
            suggestedTags={[]}
            onChange={setMetadata}
          />
          <FormSection title="Points">
            <CreditsField
              value={credits}
              helperText="Results that exist already are converted, without new builds"
              onChange={setCredits}
            />
            {hasNewCredits && rules.policy === "PENALTY" && (
              <Alert severity="info">
                The deduction for further hand-ins is not converted. Check under
                “Hand-ins” whether it still fits.
              </Alert>
            )}
            <RequiredPercentageField
              value={percentage}
              onChange={setPercentage}
            />
          </FormSection>
          <RulesSections
            rules={rules}
            ideAvailable={ideAvailable}
            onChange={setRules}
          />
        </Form>

        <StatementEditor
          value={rules.problemStatement}
          onChange={(problemStatement) =>
            setRules({ ...rules, problemStatement })
          }
        />

        <Form>
          <BuildSections
            build={build}
            showsIde={ideAvailable && rules.eduide}
            onChange={setBuild}
          />
        </Form>
        <PhaseEditor
          phases={build.phases}
          onChange={(phases) => setBuild({ ...build, phases })}
        />

        <Form>
          <AssessmentMetadataFormSection
            metadata={content.assessmentMetadata}
            isRepeatable={false}
            onChange={setAssessmentMetadata}
          />
        </Form>
        {hasSkillFields && (
          <PartSkills
            courseId={courseId}
            skills={skills}
            onChange={setSkills}
          />
        )}

        <SaveBar
          label="Save"
          problem={problem}
          error={error}
          isSaving={isSaving}
          cancelHref={pageHref}
          onSave={submit}
        />
      </div>
    </main>
  );
}

function rulesOf(exercise: Exercise): Rules {
  const { policy, releaseDate, dueDate } = exercise;
  return {
    problemStatement: exercise.problemStatement,
    releaseDate: releaseDate ? dayjs(releaseDate) : null,
    dueDate: dueDate ? dayjs(dueDate) : null,
    scoring: exercise.scoring,
    policy: policy.kind,
    policyLimit: policy.limit?.toString() ?? "",
    policyPenalty: policy.penalty?.toString() ?? "",
    localClone: exercise.localClone,
    eduide: exercise.setup!.eduide,
  };
}

function buildOf(exercise: Exercise): BuildSettings {
  const setup = exercise.setup!;
  return {
    buildImage: setup.buildImage,
    phases: setup.buildPhases.map((phase, key) => ({
      key,
      name: phase.name,
      script: phase.script,
      resultPaths: phase.resultPaths.join("\n"),
      studentLog: phase.studentLog,
      studentMessage: phase.studentMessage ?? "",
    })),
    assignmentPaths: setup.assignmentPaths.join("\n"),
    hiddenTests: setup.hiddenTests ?? "",
    network: setup.network,
    timeoutSeconds: String(setup.timeoutSeconds),
    cpuCores: String(setup.cpuMillis / 1000),
    memoryMb: String(setup.memoryMb),
    eduideTemplate: setup.eduideTemplate ?? "",
  };
}
