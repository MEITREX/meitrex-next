import type { LecturerChapterDeleteMutation } from "@/__generated__/LecturerChapterDeleteMutation.graphql";
import type { LecturerChapterFragment$key } from "@/__generated__/LecturerChapterFragment.graphql";
import { useRequest } from "@/src/request";
import { ActionMenu } from "@/components/courses/shared/ActionMenu";
import { ChapterItem } from "@/components/courses/shared/ChapterItem";
import { numberedTitle } from "@/components/courses/shared/chapters";
import { ChapterSkills } from "@/components/courses/shared/ChapterSkills";
import { existing } from "@/components/courses/shared/existing";
import { formatDay, isPast } from "@/components/courses/shared/dates";
import { ConfirmationDialog } from "@/components/dialogs/ConfirmationDialog";
import {
  Add,
  ArrowDownward,
  ArrowUpward,
  DeleteOutlined,
  EditOutlined,
} from "@mui/icons-material";
import { Button } from "@mui/material";
import { useState } from "react";
import { graphql, useFragment } from "react-relay";
import { ChapterDialog } from "./ChapterDialog";
import { LecturerSection } from "./LecturerSection";
import { OtherContents } from "./OtherContents";
import { SectionDialog } from "./SectionDialog";
import type { Chapter } from "./stages";
import { toastError } from "./toastError";

export function LecturerChapter({
  canEdit,
  index,
  isOpen,
  onToggle,
  onMoveUp,
  onMoveDown,
  _chapter,
}: {
  /** Tutors may look at a course, but only administrators change it. */
  canEdit: boolean;
  index: number;
  isOpen: boolean;
  onToggle: () => void;
  onMoveUp?: () => void;
  onMoveDown?: () => void;
  _chapter: LecturerChapterFragment$key;
}) {
  const data = useFragment(
    graphql`
      fragment LecturerChapterFragment on Chapter {
        id
        title
        description
        number
        startDate
        suggestedStartDate
        suggestedEndDate
        course {
          id
          startDate
          endDate
        }
        skills {
          id
          skillName
          skillCategory
        }
        sections {
          id
          name
          stages {
            id
            position
            requiredContents {
              id
            }
            optionalContents {
              id
            }
          }
        }
        contents {
          id
          __typename
          metadata {
            name
          }
          ...ContentLinkFragment
        }
        ...CreateContentButtonFragment
      }
    `,
    _chapter,
  );
  const chapter = { ...data, contents: existing(data.contents) };
  const [dialog, setDialog] = useState<"edit" | "delete" | "section" | null>(
    null,
  );
  const closeDialog = () => setDialog(null);
  const [deleteChapter] = useRequest<LecturerChapterDeleteMutation>(graphql`
    mutation LecturerChapterDeleteMutation($id: UUID!) {
      deleteChapter(id: $id)
    }
  `);

  function handleDelete() {
    closeDialog();
    deleteChapter({ id: chapter.id }, (store) => {
      const chapters = store
        .get(chapter.course.id)
        ?.getLinkedRecord("chapters");
      const elements = chapters?.getLinkedRecords("elements");
      if (!chapters || !elements) return;
      chapters.setLinkedRecords(
        elements.filter((x) => x?.getDataID() !== chapter.id),
        "elements",
      );
    }).catch(toastError);
  }

  return (
    <>
      <ChapterItem
        id={chapter.id}
        title={numberedTitle(index, chapter.title)}
        status={chapterSummary(chapter)}
        isOpen={isOpen}
        onToggle={onToggle}
        menu={
          canEdit && (
            <ActionMenu
              label={`Actions for chapter ${chapter.title}`}
              actions={[
                {
                  label: "Edit chapter",
                  icon: <EditOutlined />,
                  onClick: () => setDialog("edit"),
                },
                {
                  label: "Move up",
                  icon: <ArrowUpward />,
                  disabled: !onMoveUp,
                  onClick: () => onMoveUp?.(),
                },
                {
                  label: "Move down",
                  icon: <ArrowDownward />,
                  disabled: !onMoveDown,
                  onClick: () => onMoveDown?.(),
                },
                {
                  label: "Delete chapter",
                  icon: <DeleteOutlined />,
                  danger: true,
                  onClick: () => setDialog("delete"),
                },
              ]}
            />
          )
        }
      >
        {chapter.description && (
          <p className="max-w-prose wrap-anywhere whitespace-pre-line text-fg-muted">
            {chapter.description}
          </p>
        )}
        <ChapterSkills skills={chapter.skills} />
        {chapter.sections.length === 0 && (
          <p className="text-fg-muted">
            This chapter has no sections yet. A section holds stages, and
            students work through its stages one after the other.
          </p>
        )}
        {chapter.sections.map((section) => (
          <LecturerSection
            key={section.id}
            canEdit={canEdit}
            chapter={chapter}
            section={section}
          />
        ))}
        {canEdit && (
          <Button
            startIcon={<Add />}
            onClick={() => setDialog("section")}
            sx={{ alignSelf: "flex-start", ml: -1.5 }}
          >
            Add section
          </Button>
        )}
        <OtherContents canEdit={canEdit} chapter={chapter} />
      </ChapterItem>

      {dialog === "edit" && (
        <ChapterDialog
          course={chapter.course}
          chapter={chapter}
          number={chapter.number}
          onClose={closeDialog}
        />
      )}
      {dialog === "section" && (
        <SectionDialog chapterId={chapter.id} onClose={closeDialog} />
      )}
      <ConfirmationDialog
        open={dialog === "delete"}
        title="Delete chapter"
        message={`Do you really want to delete the chapter “${chapter.title}” with all its contents? This can't be undone.`}
        confirmText="Delete"
        severity="error"
        onConfirm={handleDelete}
        onCancel={closeDialog}
      />
    </>
  );
}

function chapterSummary(chapter: Chapter) {
  const { startDate, suggestedStartDate, suggestedEndDate, contents } = chapter;
  return [
    isPast(startDate) ? "Open" : `Opens on ${formatDay(startDate)}`,
    suggestedStartDate &&
      suggestedEndDate &&
      `planned for ${formatDay(suggestedStartDate)} to ${formatDay(suggestedEndDate)}`,
    contents.length === 0
      ? "no contents yet"
      : contents.length === 1
        ? "1 content"
        : `${contents.length} contents`,
  ]
    .filter(Boolean)
    .join(", ");
}
