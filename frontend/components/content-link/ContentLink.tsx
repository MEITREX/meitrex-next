import type { ContentLinkFragment$key } from "@/__generated__/ContentLinkFragment.graphql";
import { formatDay } from "@/components/courses/shared/dates";
import { TypeChip } from "@/components/ui/TypeChip";
import { PageView, usePageView } from "@/src/currentView";
import { Link } from "@/src/navigation";
import type { ReactNode } from "react";
import { graphql, useFragment } from "react-relay";
import { ContentIcon } from "./ContentIcon";
import { ContentStatus } from "./ContentStatus";
import { contentKind } from "./contentKind";
import { MediaSummaryButton } from "./MediaSummaryButton";

/** Background colours of the content types by their GraphQL name. */
export const ContentTypeToColor: Record<string, string> = {
  MediaContent: "var(--mx-media-soft)",
  FlashcardSetAssessment: "var(--mx-flashcards-soft)",
  QuizAssessment: "var(--mx-quiz-soft)",
  AssignmentAssessment: "var(--mx-assignment-soft)",
  SubmissionAssessment: "var(--mx-assignment-soft)",
  UmlAssessment: "var(--mx-assignment-soft)",
};

export type ContentChip = { key: string; label: string; color?: string };
export type ContentSize = "small" | "normal";

/** What there is to say about a content, for links, cards and buttons. */
export function useContentInfo(
  _content: ContentLinkFragment$key,
  courseId: string,
) {
  const content = useFragment(
    graphql`
      fragment ContentLinkFragment on Content {
        __typename
        id
        isAvailableToBeWorkedOn
        metadata {
          name
          tagNames
          suggestedDate
        }
        userProgressData {
          isLearned
          isDueForReview
        }

        ... on MediaContent {
          mediaRecords {
            id
            name
            type
            pageCount
            durationSeconds
            aiProcessingProgress {
              state
            }
            suggestedTags
            summary
          }
          aiProcessingProgress {
            state
          }
        }

        ... on FlashcardSetAssessment {
          items {
            id
          }
        }

        ... on SubmissionAssessment {
          dueDate
        }

        ... on AssignmentAssessment {
          assignment {
            assignmentType
            date
            programmingExercise {
              assessmentId
              dueDate
            }
          }
        }
      }
    `,
    _content,
  );
  const records = content.mediaRecords ?? [];
  const kind = contentKind(content.__typename, {
    mediaTypes: records.map(({ type }) => type),
    assignmentType: content.assignment?.assignmentType,
  });

  return {
    content,
    kind,
    href: `/courses/${courseId}/${kind.path}/${content.id}`,
    details: contentSize(content.__typename, records, content.items?.length),
    dueDate:
      content.dueDate ??
      content.assignment?.programmingExercise?.dueDate ??
      (content.assignment?.assignmentType === "EXERCISE_SHEET"
        ? content.assignment.date
        : null),
  };
}

function contentSize(
  typename: string,
  records: readonly {
    readonly pageCount?: number | null;
    readonly durationSeconds?: number | null;
  }[],
  itemCount = 0,
) {
  if (typename === "FlashcardSetAssessment" && itemCount > 0) {
    return itemCount === 1 ? "1 card" : `${itemCount} cards`;
  }
  if (records.length > 1) return `${records.length} files`;
  const [record] = records;
  if (record?.durationSeconds) {
    return `${Math.max(1, Math.round(record.durationSeconds / 60))} min`;
  }
  if (record?.pageCount) {
    return record.pageCount === 1 ? "1 page" : `${record.pageCount} pages`;
  }
  return null;
}

/**
 * Card that names a content and leads to it. Students see whether it is done,
 * planned or locked; lecturers see when it is planned and what needs attention.
 */
export function ContentLink({
  disabled = false,
  optional = false,
  extra_chips = [],
  size = "normal",
  isNext = false,
  menu,
  _content,
  courseId,
}: {
  disabled?: boolean;
  optional?: boolean;
  extra_chips?: ContentChip[];
  size?: ContentSize;
  /** Highlights the content the student should work on next. */
  isNext?: boolean;
  /** Button at the end of the card. */
  menu?: ReactNode;
  _content: ContentLinkFragment$key;
  courseId: string;
}) {
  const [pageView] = usePageView();
  const isStudent = pageView === PageView.Student;
  const { content, kind, href, details, dueDate } = useContentInfo(
    _content,
    courseId,
  );
  const { metadata, userProgressData: progress } = content;
  // Contents that a dialog has just created may lack some fields.
  if (!metadata?.suggestedDate || !progress) return null;

  const records = content.mediaRecords ?? [];
  const isLocked = disabled || (isStudent && !content.isAvailableToBeWorkedOn);
  const isSmall = size === "small";
  const notes = [
    details,
    optional && "optional",
    ...extra_chips.map(({ label }) => label),
    ...(isStudent
      ? []
      : [
          [content, ...records].some(({ aiProcessingProgress }) =>
            ["ENQUEUED", "PROCESSING"].includes(
              aiProcessingProgress?.state ?? "",
            ),
          ) && "processing",
          metadata.tagNames.length === 0 &&
            records.some(({ suggestedTags }) => suggestedTags.length > 0) &&
            "new tags available",
        ]),
  ].filter(Boolean);

  const body = (
    <>
      <ContentIcon
        kind={kind}
        isDone={isStudent && progress.isLearned}
        isLocked={isLocked}
        small={isSmall}
      />
      {/* where it is narrow, the status moves below the name */}
      <span className="flex min-w-0 grow flex-wrap items-center gap-x-3 gap-y-1">
        <span className="flex min-w-0 grow basis-40 flex-col gap-1">
          <span className="flex flex-wrap items-center gap-x-2 gap-y-0.5">
            <TypeChip type={kind.type}>{kind.label}</TypeChip>
            {notes.length > 0 && (
              <span className="text-[13px]/5 text-fg-muted">
                {notes.join(", ")}
              </span>
            )}
          </span>
          <span
            className={`leading-[21px] font-medium wrap-anywhere ${
              isSmall ? "text-sm" : ""
            } ${isLocked ? "text-fg-muted" : ""}`}
          >
            {metadata.name}
          </span>
        </span>
        {isStudent ? (
          <ContentStatus
            isLocked={isLocked}
            isLearned={progress.isLearned}
            isDueForReview={progress.isDueForReview}
            suggestedDate={metadata.suggestedDate}
            dueDate={dueDate}
            isNext={isNext}
          />
        ) : (
          <span className="text-[13px]/[18px] whitespace-nowrap text-fg-muted">
            Suggested for {formatDay(metadata.suggestedDate)}
          </span>
        )}
      </span>
    </>
  );
  const bodyClass = `flex min-w-0 grow items-center gap-3 rounded-box ${
    isSmall ? "min-h-14 px-2.5 py-2" : "min-h-19 px-3.5 py-3"
  }`;

  return (
    <div
      data-focus-item
      className={`flex w-full min-w-0 items-center rounded-box bg-surface text-fg ${
        isNext && !isLocked
          ? "border-2 border-primary"
          : "border border-line-strong"
      }`}
    >
      {isLocked ? (
        <div className={bodyClass}>{body}</div>
      ) : (
        <Link href={href} className={`${bodyClass} hover:bg-surface-hover`}>
          {body}
        </Link>
      )}
      {!isLocked && !isSmall && (
        <MediaSummaryButton contentName={metadata.name} records={records} />
      )}
      {menu}
    </div>
  );
}
