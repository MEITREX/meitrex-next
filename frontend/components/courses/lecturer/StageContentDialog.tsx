import { contentKind } from "@/components/content-link/contentKind";
import { AppDialog } from "@/components/ui/AppDialog";
import { OpenInNew } from "@mui/icons-material";
import {
  Alert,
  Button,
  Checkbox,
  FormControlLabel,
  IconButton,
  Switch,
} from "@mui/material";
import { groupBy, without } from "lodash-es";
import { Link } from "@/src/navigation";
import { useState } from "react";
import { CreateContentButton } from "./CreateContentButton";
import {
  type Chapter,
  type ChapterContent,
  chapterStages,
  contentName,
  type StageInfo,
} from "./stages";
import { useStageRequests } from "./useStageRequests";

const groupNames: Record<string, string> = {
  FlashcardSetAssessment: "Flashcards",
  MediaContent: "Media",
  QuizAssessment: "Quizzes",
  SubmissionAssessment: "Submissions",
  UmlAssessment: "UML exercises",
  AssignmentAssessment: "Exercise sheets, tests and programming",
};

/** Chooses which contents of the chapter belong to a stage. */
export function StageContentDialog({
  chapter,
  stage,
  onClose,
}: {
  chapter: Chapter;
  stage: StageInfo;
  onClose: () => void;
}) {
  const { isBusy, saveStage } = useStageRequests();
  const [error, setError] = useState<string | null>(null);
  const [required, setRequired] = useState(stage.required);
  const [optional, setOptional] = useState(stage.optional);
  const [hidesSelected, setHidesSelected] = useState(false);
  const selected = [...required, ...optional];

  // What is created from here is meant for this stage.
  const [hasCreated, setHasCreated] = useState(false);
  const ids = chapter.contents.map(({ id }) => id);
  const [knownIds, setKnownIds] = useState(ids);
  const newIds = without(ids, ...knownIds);
  if (newIds.length > 0) {
    setKnownIds([...knownIds, ...newIds]);
    if (hasCreated) setRequired([...required, ...newIds]);
  }

  const otherStages = chapterStages(chapter).filter(
    ({ id }) => id !== stage.id,
  );
  const isEmpty = chapter.contents.length === 0;
  const groups = groupBy(
    chapter.contents.filter(
      ({ id }) => !hidesSelected || !selected.includes(id),
    ),
    ({ __typename }) => __typename,
  );

  function toggle(id: string) {
    if (selected.includes(id)) {
      setRequired(without(required, id));
      setOptional(without(optional, id));
    } else {
      setRequired([...required, id]);
    }
  }

  function setIsRequired(id: string, isRequired: boolean) {
    setRequired(
      isRequired ? [...without(required, id), id] : without(required, id),
    );
    setOptional(
      isRequired ? without(optional, id) : [...without(optional, id), id],
    );
  }

  function handleSave() {
    setError(null);
    saveStage({ ...stage, required, optional }).then(onClose, (error: Error) =>
      setError(error.message),
    );
  }

  return (
    <AppDialog
      open
      title={`Contents of ${stage.name}`}
      onClose={onClose}
      actions={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="contained" loading={isBusy} onClick={handleSave}>
            Save
          </Button>
        </>
      }
    >
      {error && (
        <Alert severity="error" sx={{ mb: 2 }}>
          {error}
        </Alert>
      )}
      <p className="text-fg-muted">
        {isEmpty
          ? "This chapter has no contents yet. Create one to add it to the stage."
          : "Students have to finish the required contents to open the next stage."}
      </p>
      <div className="mt-3 flex flex-wrap items-center justify-between gap-2">
        <CreateContentButton
          _chapter={chapter}
          stage={stage}
          onCreate={() => setHasCreated(true)}
        />
        {!isEmpty && (
          <FormControlLabel
            control={
              <Switch
                checked={hidesSelected}
                onChange={(_, checked) => setHidesSelected(checked)}
              />
            }
            label="Hide selected"
            sx={{ mr: 0 }}
          />
        )}
      </div>
      <div className="mt-4 flex flex-col gap-3">
        {Object.entries(groups).map(([typename, contents]) => (
          <details key={typename} open>
            <summary className="min-h-tap cursor-pointer content-center font-medium">
              {groupNames[typename] ?? typename} ({contents.length})
            </summary>
            <ul className="divide-y divide-line">
              {contents.map((content) => (
                <ContentRow
                  key={content.id}
                  courseId={chapter.course.id}
                  content={content}
                  otherStage={otherStages.find((other) =>
                    [...other.required, ...other.optional].includes(content.id),
                  )}
                  isSelected={selected.includes(content.id)}
                  isRequired={required.includes(content.id)}
                  onToggle={() => toggle(content.id)}
                  onRequiredChange={(isRequired) =>
                    setIsRequired(content.id, isRequired)
                  }
                />
              ))}
            </ul>
          </details>
        ))}
      </div>
    </AppDialog>
  );
}

function ContentRow({
  courseId,
  content,
  otherStage,
  isSelected,
  isRequired,
  onToggle,
  onRequiredChange,
}: {
  courseId: string;
  content: ChapterContent;
  /** The stage that holds the content already; it can only be in one. */
  otherStage?: StageInfo;
  isSelected: boolean;
  isRequired: boolean;
  onToggle: () => void;
  onRequiredChange: (isRequired: boolean) => void;
}) {
  const name = contentName(content);
  return (
    <li className="flex items-center gap-2 py-1">
      <div className="flex min-w-0 grow flex-wrap items-center justify-between gap-x-4">
        <FormControlLabel
          disabled={otherStage !== undefined}
          control={<Checkbox checked={isSelected} onChange={onToggle} />}
          label={
            <>
              <span className="wrap-anywhere">{name}</span>
              {otherStage && (
                <span className="block text-[13px]/[18px] wrap-anywhere">
                  In {otherStage.name}
                </span>
              )}
            </>
          }
          sx={{ mr: 0 }}
        />
        {isSelected && (
          <FormControlLabel
            control={
              <Switch
                size="small"
                checked={isRequired}
                onChange={(_, checked) => onRequiredChange(checked)}
              />
            }
            label={isRequired ? "Required" : "Optional"}
            className="max-sm:pl-9"
            sx={{ mr: 0 }}
          />
        )}
      </div>
      <IconButton
        component={Link}
        href={`/courses/${courseId}/${contentKind(content.__typename).path}/${content.id}`}
        aria-label={`Open ${name}`}
      >
        <OpenInNew fontSize="small" />
      </IconButton>
    </li>
  );
}
