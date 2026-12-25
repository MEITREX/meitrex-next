import type { StudentChapterFragment$data } from "@/__generated__/StudentChapterFragment.graphql";
import { ContentLink } from "@/components/content-link/ContentLink";
import { ChapterSection } from "@/components/courses/shared/ChapterItem";
import { existing } from "@/components/courses/shared/existing";
import {
  ContentGrid,
  StageItem,
  StageItems,
  type StageStatus,
} from "@/components/courses/shared/StageItem";
import { orderBy } from "lodash-es";

type Section = StudentChapterFragment$data["sections"][number];
type Stage = Section["stages"][number];

/** The stages of a section, and what a student has to do to open them. */
export function StudentSection({
  courseId,
  section,
  chapterLock,
  nextContentId,
}: {
  courseId: string;
  section: Section;
  /** Why the whole chapter is locked, if it is. */
  chapterLock?: string;
  nextContentId?: string;
}) {
  const stages = orderBy(section.stages, (stage) => stage.position)
    .map((stage) => ({
      ...stage,
      requiredContents: existing(stage.requiredContents),
      optionalContents: existing(stage.optionalContents),
    }))
    .filter(
      (stage) =>
        stage.requiredContents.length + stage.optionalContents.length > 0,
    );
  if (stages.length === 0) return null;
  const isDone = stages.every(isStageDone);

  return (
    <ChapterSection
      title={
        <>
          {section.name}
          {isDone && (
            <span className="font-normal text-fg-muted">, completed</span>
          )}
        </>
      }
    >
      <StageItems>
        {stages.map((stage, index) => {
          const status = stageStatus(stage);
          return (
            <StageItem
              key={stage.id}
              number={index + 1}
              status={status}
              note={
                status === "locked"
                  ? (chapterLock ?? lockReason(stages, index))
                  : stageNotes[status]
              }
            >
              <ContentGrid>
                {stage.requiredContents.map((content) => (
                  <ContentLink
                    key={content.id}
                    courseId={courseId}
                    _content={content}
                    isNext={content.id === nextContentId}
                  />
                ))}
                {stage.optionalContents.map((content) => (
                  <ContentLink
                    key={content.id}
                    courseId={courseId}
                    _content={content}
                    isNext={content.id === nextContentId}
                    optional
                  />
                ))}
              </ContentGrid>
            </StageItem>
          );
        })}
      </StageItems>
    </ChapterSection>
  );
}

const stageNotes = { done: "done", started: "in progress", open: "open" };

const contentsOf = (stage: Stage) => [
  ...stage.requiredContents,
  ...stage.optionalContents,
];

/** Only required contents count; without any, a stage is done with all others. */
function isStageDone({ requiredContents, optionalContents }: Stage) {
  return (
    requiredContents.length > 0 ? requiredContents : optionalContents
  ).every((content) => content.userProgressData.isLearned);
}

function stageStatus(stage: Stage): StageStatus {
  if (isStageDone(stage)) return "done";
  if (!stage.isAvailableToBeWorkedOn) return "locked";
  return contentsOf(stage).some(
    ({ userProgressData }) => userProgressData.isLearned,
  )
    ? "started"
    : "open";
}

/** The nearest earlier stage that still requires something keeps a stage shut. */
function lockReason(stages: Stage[], index: number) {
  const blocking = stages.findLastIndex(
    (stage, i) =>
      i < index && stage.requiredContents.length > 0 && !isStageDone(stage),
  );
  return blocking < 0 ? "locked" : `finish stage ${blocking + 1} first`;
}
