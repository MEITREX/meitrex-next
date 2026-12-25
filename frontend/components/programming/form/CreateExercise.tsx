import type { CreateExerciseMutation } from "@/__generated__/CreateExerciseMutation.graphql";
import type { CreateExercisePlaceMutation } from "@/__generated__/CreateExercisePlaceMutation.graphql";
import type { CreateExerciseQuery } from "@/__generated__/CreateExerciseQuery.graphql";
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
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { MenuItem, TextField } from "@mui/material";
import { useRouter, useSearchParams } from "@/src/navigation";
import { useRef, useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { errorText, useRequest } from "@/src/request";
import { addContentToChapter } from "@/components/assignment/shared/addContentToChapter";
import { useIsCourseAdmin } from "../useIsCourseAdmin";
import { usePublicSettings } from "@/src/publicSettings";
import { NO_SKILLS, toSkillInputs } from "./items";
import {
  type Placement,
  PlacementSection,
  stagesOf,
  useChapters,
} from "./PlacementSection";
import {
  CreditsField,
  isPercentage,
  RequiredPercentageField,
} from "./PointsFields";
import { FIELD, RulesSections } from "./RulesSections";
import { FORM_PAGE, SaveBar } from "./SaveBar";
import {
  changedRules,
  isPositive,
  NEW_RULES,
  problemWithRules,
  toNumber,
} from "./settings";
import { StatementEditor } from "./StatementEditor";
import { useSaveExercise } from "./useSaveExercise";

const SHORT_NAME = /^[a-z][a-z0-9-]{1,30}$/;

/**
 * Page that creates a programming exercise. The address can name the place:
 * `?chapterId=…&stageId=…`.
 */
export function CreateExercise({ courseId }: { courseId: string }) {
  const { isOn } = usePublicSettings(courseId);
  const isAdmin = useIsCourseAdmin(courseId);

  if (!isAdmin) {
    return (
      <PageError
        title="New programming exercise"
        message="Only administrators of the course can create exercises."
      />
    );
  }
  if (!isOn("programming.available")) {
    return (
      <main>
        <PageHeader title="New programming exercise" back />
        <EmptyState title="Programming exercises are switched off" />
      </main>
    );
  }
  return (
    <CreateForm
      courseId={courseId}
      ideAvailable={isOn("programming.ide.available")}
    />
  );
}

function CreateForm({
  courseId,
  ideAvailable,
}: {
  courseId: string;
  ideAvailable: boolean;
}) {
  const router = useRouter();
  const searchParams = useSearchParams();
  const { coursesByIds, programmingLanguageTemplates: languages } =
    useLazyLoadQuery<CreateExerciseQuery>(
      graphql`
        query CreateExerciseQuery($courseId: UUID!) {
          programmingLanguageTemplates {
            id
            name
            defaultImage
          }
          coursesByIds(ids: [$courseId]) {
            id
            title
            ...PlacementSectionFragment
          }
        }
      `,
      { courseId },
    );
  const course = coursesByIds[0];
  const chapters = useChapters(course);

  const [placement, setPlacement] = useState<Placement>(() => {
    const wanted = searchParams.get("chapterId");
    const chapter = chapters.find(({ id }) => id === wanted) ?? chapters[0];
    const stage = stagesOf(chapter).find(
      ({ id }) => id === searchParams.get("stageId"),
    );
    return {
      chapterId: chapter?.id ?? "",
      stageId: stage?.id ?? "",
      isRequired: true,
    };
  });
  const [metadata, setMetadata] = useState<ContentMetadataPayload | null>(null);
  const [assessmentMetadata, setAssessmentMetadata] =
    useState<AssessmentMetadataPayload | null>(null);
  const [skills, setSkills] = useState(NO_SKILLS);
  const [typedShortName, setShortName] = useState<string | null>(null);
  const [language, setLanguage] = useState(languages[0]?.id ?? "");
  const [credits, setCredits] = useState("10");
  const [percentage, setPercentage] = useState("50");
  const [rules, setRules] = useState(NEW_RULES);
  const [error, setError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);
  /** What is done already, if a later step failed. */
  const [createdId, setCreatedId] = useState<string | null>(null);
  const isPlaced = useRef(false);

  const [create, place, save] = [useCreate(), usePlace(), useSaveExercise()];

  // Follows the name until somebody types another one.
  const shortName = typedShortName ?? toShortName(metadata?.name ?? "");
  const stage = stagesOf(
    chapters.find(({ id }) => id === placement.chapterId),
  ).find(({ id }) => id === placement.stageId);

  const problem = !placement.chapterId
    ? "The course needs a chapter first."
    : !metadata
      ? "Enter name and suggested date."
      : !assessmentMetadata
        ? "Choose a skill type."
        : !language
          ? "Choose a language."
          : !SHORT_NAME.test(shortName)
            ? "Enter a short name."
            : !isPositive(credits)
              ? "Enter the points."
              : !isPercentage(percentage)
                ? "Enter what is needed to pass."
                : problemWithRules(rules, ideAvailable);

  async function submit() {
    if (problem || !metadata || !assessmentMetadata) return;
    setError(null);
    setIsSaving(true);
    let id = createdId;
    try {
      if (!id) {
        const { createProgrammingAssessment } = await create(
          {
            assessmentInput: {
              metadata: {
                ...metadata,
                type: "ASSIGNMENT",
                chapterId: placement.chapterId,
              },
              assessmentMetadata,
              items:
                skills.associatedSkills.length > 0
                  ? [
                      {
                        associatedBloomLevels: skills.associatedBloomLevels,
                        associatedSkills: skills.associatedSkills,
                      },
                    ]
                  : [],
            },
            input: {
              shortName,
              languageTemplate: language,
              totalCredits: toNumber(credits),
              requiredPercentage: toNumber(percentage) / 100,
              problemStatement: rules.problemStatement,
              releaseDate: rules.releaseDate?.toISOString(),
              dueDate: rules.dueDate?.toISOString(),
            },
          },
          (store, data) => {
            if (!data) return;
            addContentToChapter(
              store,
              placement.chapterId,
              data.createProgrammingAssessment.id,
              { isInStage: !!stage },
            );
          },
        );
        id = createProgrammingAssessment.id;
        setCreatedId(id);
      }
      if (stage && !isPlaced.current) {
        const ids = (contents: readonly { readonly id: string }[]) =>
          contents.map((content) => content.id);
        await place({
          sectionId: stage.sectionId,
          stage: {
            id: stage.id,
            requiredContents: [
              ...ids(stage.requiredContents),
              ...(placement.isRequired ? [id] : []),
            ],
            optionalContents: [
              ...ids(stage.optionalContents),
              ...(placement.isRequired ? [] : [id]),
            ],
          },
        });
        isPlaced.current = true;
      }
      // Statement and dates are saved already, unless they were changed after
      // a first attempt that failed here.
      const { problemStatement, releaseDate, dueDate } = rules;
      const input = changedRules(
        createdId
          ? NEW_RULES
          : { ...NEW_RULES, problemStatement, releaseDate, dueDate },
        rules,
      );
      if (Object.keys(input).length > 0) {
        await save({ assessmentId: id, input });
      }
      router.push(`/courses/${courseId}/assignment/${id}`);
    } catch (failure) {
      setError(errorText(failure));
      setIsSaving(false);
    }
  }

  const template = languages.find(({ id }) => id === language);
  const courseHref = `/courses/${courseId}`;
  return (
    <main className={FORM_PAGE}>
      <PageHeader
        title="New programming exercise"
        back={{ href: courseHref, label: course.title }}
      />
      <div className="flex flex-col gap-4">
        <Form>
          <ContentMetadataFormSection
            suggestedTags={[]}
            onChange={setMetadata}
          />
          <PlacementSection
            chapters={chapters}
            placement={placement}
            disabled={!!createdId}
            onChange={setPlacement}
          />
          <FormSection
            title="Code"
            subtitle="You get three repositories with a small example: template, solution and tests. Image, phases and limits of the build can be changed after the exercise was created."
          >
            <TextField
              select
              required
              className={FIELD}
              label="Language"
              value={language}
              disabled={!!createdId}
              helperText={
                template
                  ? `Can't be changed later. Builds use ${template.defaultImage}.`
                  : "No language is offered. Ask the administrators of MEITREX."
              }
              onChange={(event) => setLanguage(event.target.value)}
            >
              {languages.map(({ id, name }) => (
                <MenuItem key={id} value={id}>
                  {name}
                </MenuItem>
              ))}
            </TextField>
            <TextField
              required
              className={FIELD}
              label="Short name"
              value={shortName}
              disabled={!!createdId}
              error={!!shortName && !SHORT_NAME.test(shortName)}
              helperText="Part of the repository address, so it can't be changed later. 2 to 31 small letters, digits and hyphens."
              onChange={(event) => setShortName(event.target.value)}
              slotProps={{
                htmlInput: { autoCapitalize: "none", spellCheck: false },
              }}
            />
          </FormSection>
          <FormSection title="Points">
            <CreditsField
              value={credits}
              disabled={!!createdId}
              onChange={setCredits}
            />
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
          <AssessmentMetadataFormSection
            isRepeatable={false}
            onChange={setAssessmentMetadata}
          />
        </Form>
        <PartSkills courseId={courseId} skills={skills} onChange={setSkills} />

        <SaveBar
          label={createdId ? "Try again" : "Create exercise"}
          problem={problem}
          error={
            error &&
            (createdId
              ? `The exercise was created, but not all settings were saved. ${error}`
              : error)
          }
          isSaving={isSaving}
          cancelHref={
            createdId ? `${courseHref}/assignment/${createdId}` : courseHref
          }
          cancelLabel={createdId ? "Open the exercise" : "Cancel"}
          onSave={submit}
        />
      </div>
    </main>
  );
}

function useCreate() {
  const [run] = useRequest<CreateExerciseMutation>(graphql`
    mutation CreateExerciseMutation(
      $assessmentInput: CreateAssessmentInput!
      $input: CreateProgrammingExerciseInput!
    ) {
      createProgrammingAssessment(
        assessmentInput: $assessmentInput
        input: $input
      ) {
        id
        ...ContentLinkFragment
      }
    }
  `);
  return run;
}

function usePlace() {
  const [run] = useRequest<CreateExercisePlaceMutation>(graphql`
    mutation CreateExercisePlaceMutation(
      $sectionId: UUID!
      $stage: UpdateStageInput!
    ) {
      mutateSection(sectionId: $sectionId) {
        updateStage(input: $stage) {
          id
          requiredContents {
            id
          }
          optionalContents {
            id
          }
        }
      }
    }
  `);
  return run;
}

const UMLAUTS: Record<string, string> = { ä: "ae", ö: "oe", ü: "ue", ß: "ss" };

/** "2. Binäre Suche" becomes "binaere-suche". */
function toShortName(name: string) {
  return name
    .toLowerCase()
    .replace(/[äöüß]/g, (letter) => UMLAUTS[letter])
    .normalize("NFD")
    .replace(/\p{M}/gu, "")
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^[^a-z]+/, "")
    .slice(0, 31)
    .replace(/-+$/, "");
}
