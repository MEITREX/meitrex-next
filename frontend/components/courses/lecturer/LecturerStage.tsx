import { ContentLink } from "@/components/content-link/ContentLink";
import { ActionMenu } from "@/components/courses/shared/ActionMenu";
import { ContentGrid, StageItem } from "@/components/courses/shared/StageItem";
import { ConfirmationDialog } from "@/components/dialogs/ConfirmationDialog";
import {
  ArrowDownward,
  ArrowUpward,
  DeleteOutlined,
  EditNote,
  LowPriority,
  PriorityHigh,
  RemoveCircleOutlined,
  SwapVert,
} from "@mui/icons-material";
import { Button } from "@mui/material";
import { useState } from "react";
import { MoveContentDialog } from "./MoveContentDialog";
import {
  type Chapter,
  type ChapterContent,
  chapterStages,
  contentName,
  moveItem,
  type StageInfo,
} from "./stages";
import { toastError } from "./toastError";
import { useStageRequests } from "./useStageRequests";

export function LecturerStage({
  canEdit,
  chapter,
  stage,
  stageIds,
  onChooseContents,
}: {
  canEdit: boolean;
  chapter: Chapter;
  stage: StageInfo;
  /** All stages of the section in their order. */
  stageIds: string[];
  onChooseContents: () => void;
}) {
  const { deleteStage, isBusy, orderStages, saveStage } = useStageRequests();
  const [isDeleting, setIsDeleting] = useState(false);
  const [moved, setMoved] = useState<ChapterContent | null>(null);
  const hasOtherStages = chapterStages(chapter).length > 1;
  const contentIds = [...stage.required, ...stage.optional];

  const save = (change: Partial<StageInfo>) => {
    saveStage({ ...stage, ...change }).catch(toastError);
  };
  const moveStage = (by: -1 | 1) => {
    const order = moveItem(stageIds, stage.id, by);
    if (order) orderStages(stage.sectionId, order).catch(toastError);
  };

  function contentMenu(content: ChapterContent) {
    const isOptional = stage.optional.includes(content.id);
    // Required contents come first, so each group has an order of its own.
    const group = isOptional ? "optional" : "required";
    const up = moveItem(stage[group], content.id, -1);
    const down = moveItem(stage[group], content.id, 1);
    const required = stage.required.filter((id) => id !== content.id);
    const optional = stage.optional.filter((id) => id !== content.id);
    return (
      <ActionMenu
        label={`Actions for ${contentName(content)}`}
        actions={[
          {
            label: "Move up",
            icon: <ArrowUpward />,
            disabled: !up || isBusy,
            onClick: () => up && save({ [group]: up }),
          },
          {
            label: "Move down",
            icon: <ArrowDownward />,
            disabled: !down || isBusy,
            onClick: () => down && save({ [group]: down }),
          },
          isOptional
            ? {
                label: "Make required",
                icon: <PriorityHigh />,
                disabled: isBusy,
                onClick: () =>
                  save({ required: [...required, content.id], optional }),
              }
            : {
                label: "Make optional",
                icon: <LowPriority />,
                disabled: isBusy,
                onClick: () =>
                  save({ required, optional: [...optional, content.id] }),
              },
          {
            label: "Move to another stage",
            icon: <SwapVert />,
            disabled: !hasOtherStages,
            onClick: () => setMoved(content),
          },
          {
            label: "Remove from stage",
            icon: <RemoveCircleOutlined />,
            disabled: isBusy,
            onClick: () => save({ required, optional }),
          },
        ]}
      />
    );
  }

  return (
    <StageItem
      number={stage.number}
      menu={
        canEdit && (
          <ActionMenu
            label={`Actions for ${stage.name}`}
            actions={[
              {
                label: "Move up",
                icon: <ArrowUpward />,
                disabled: isBusy || stage.id === stageIds[0],
                onClick: () => moveStage(-1),
              },
              {
                label: "Move down",
                icon: <ArrowDownward />,
                disabled: isBusy || stage.id === stageIds.at(-1),
                onClick: () => moveStage(1),
              },
              {
                label: "Delete stage",
                icon: <DeleteOutlined />,
                danger: true,
                onClick: () => setIsDeleting(true),
              },
            ]}
          />
        )
      }
    >
      {contentIds.length === 0 ? (
        <p className="text-fg-muted">
          No contents yet. Students don&apos;t see empty stages.
        </p>
      ) : (
        <ContentGrid>
          {contentIds.map((id) => {
            const content = chapter.contents.find((x) => x.id === id);
            return (
              content && (
                <ContentLink
                  key={id}
                  courseId={chapter.course.id}
                  _content={content}
                  optional={stage.optional.includes(id)}
                  menu={canEdit && contentMenu(content)}
                />
              )
            );
          })}
        </ContentGrid>
      )}
      {canEdit && (
        <Button
          startIcon={<EditNote />}
          onClick={onChooseContents}
          sx={{ alignSelf: "flex-start", ml: -1.5 }}
        >
          {contentIds.length === 0 ? "Add contents" : "Edit contents"}
        </Button>
      )}

      {moved && (
        <MoveContentDialog
          chapter={chapter}
          content={moved}
          from={stage}
          onClose={() => setMoved(null)}
        />
      )}
      <ConfirmationDialog
        open={isDeleting}
        title="Delete stage"
        message="Do you really want to delete this stage? Its contents stay in the chapter."
        confirmText="Delete"
        severity="error"
        onConfirm={() => {
          setIsDeleting(false);
          deleteStage(stage.sectionId, stage.id).catch(toastError);
        }}
        onCancel={() => setIsDeleting(false)}
      />
    </StageItem>
  );
}
