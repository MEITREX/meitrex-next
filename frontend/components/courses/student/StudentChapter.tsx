import type { StudentChapterFragment$key } from "@/__generated__/StudentChapterFragment.graphql";
import { ContentLink } from "@/components/content-link/ContentLink";
import {
  ChapterItem,
  ChapterSection,
} from "@/components/courses/shared/ChapterItem";
import {
  chapterStatus,
  chapterStatusText,
  numberedTitle,
} from "@/components/courses/shared/chapters";
import { ChapterSkills } from "@/components/courses/shared/ChapterSkills";
import { formatDay } from "@/components/courses/shared/dates";
import { existing } from "@/components/courses/shared/existing";
import { ProgressRing } from "@/components/courses/shared/ProgressRing";
import { ContentGrid } from "@/components/courses/shared/StageItem";
import { LockOutlined } from "@mui/icons-material";
import { graphql, useFragment } from "react-relay";
import { StudentSection } from "./StudentSection";

export function StudentChapter({
  courseId,
  index,
  isOpen,
  onToggle,
  nextContentId,
  _chapter,
}: {
  courseId: string;
  index: number;
  isOpen: boolean;
  onToggle: () => void;
  nextContentId?: string;
  _chapter: StudentChapterFragment$key;
}) {
  const chapter = useFragment(
    graphql`
      fragment StudentChapterFragment on Chapter {
        id
        title
        description
        startDate
        suggestedStartDate
        suggestedEndDate
        userProgress {
          progress
          completedContents
          totalContents
        }
        skills {
          id
          skillName
          skillCategory
          skillValue {
            skillValue
          }
        }
        sections {
          id
          name
          stages {
            id
            position
            isAvailableToBeWorkedOn
            requiredContents {
              id
              userProgressData {
                isLearned
              }
              ...ContentLinkFragment
            }
            optionalContents {
              id
              userProgressData {
                isLearned
              }
              ...ContentLinkFragment
            }
          }
        }
        contentsWithNoSection {
          id
          ...ContentLinkFragment
        }
      }
    `,
    _chapter,
  );
  const otherContents = existing(chapter.contentsWithNoSection);
  const status = chapterStatus(chapter);
  const opening = formatDay(chapter.startDate);

  return (
    <ChapterItem
      id={chapter.id}
      title={numberedTitle(index, chapter.title)}
      status={chapterStatusText(chapter)}
      isOpen={isOpen}
      onToggle={onToggle}
      indicator={
        status === "locked" ? (
          <span className="flex size-12 flex-none items-center justify-center rounded-full bg-surface-muted text-fg-muted">
            <LockOutlined />
          </span>
        ) : status === "empty" ? null : (
          <ProgressRing value={chapter.userProgress.progress} />
        )
      }
    >
      {status === "locked" && (
        <p className="text-fg-muted">
          The contents of this chapter open on {opening}.
        </p>
      )}
      {status === "empty" && (
        <p className="text-fg-muted">
          Your lecturers have not added any contents to this chapter yet.
        </p>
      )}
      {chapter.description && (
        <p className="max-w-prose wrap-anywhere whitespace-pre-line text-fg-muted">
          {chapter.description}
        </p>
      )}
      <ChapterSkills skills={chapter.skills} />
      {chapter.sections.map((section) => (
        <StudentSection
          key={section.id}
          courseId={courseId}
          section={section}
          chapterLock={
            status === "locked" ? `locked until ${opening}` : undefined
          }
          nextContentId={nextContentId}
        />
      ))}
      {otherContents.length > 0 && (
        <ChapterSection title="Other contents">
          <ContentGrid>
            {otherContents.map((content) => (
              <ContentLink
                key={content.id}
                courseId={courseId}
                _content={content}
              />
            ))}
          </ContentGrid>
        </ChapterSection>
      )}
    </ChapterItem>
  );
}
