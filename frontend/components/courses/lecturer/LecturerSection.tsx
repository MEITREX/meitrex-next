import type { LecturerSectionDeleteMutation } from "@/__generated__/LecturerSectionDeleteMutation.graphql";
import { useRequest } from "@/src/request";
import { ActionMenu } from "@/components/courses/shared/ActionMenu";
import { ChapterSection } from "@/components/courses/shared/ChapterItem";
import { StageItems } from "@/components/courses/shared/StageItem";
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
import { graphql } from "react-relay";
import { LecturerStage } from "./LecturerStage";
import { SectionDialog } from "./SectionDialog";
import { StageContentDialog } from "./StageContentDialog";
import { type Chapter, chapterStages, moveItem } from "./stages";
import { toastError } from "./toastError";
import { useStageRequests } from "./useStageRequests";

export function LecturerSection({
  canEdit,
  chapter,
  section,
}: {
  canEdit: boolean;
  chapter: Chapter;
  section: Chapter["sections"][number];
}) {
  const stages = chapterStages(chapter).filter(
    ({ sectionId }) => sectionId === section.id,
  );
  const [dialog, setDialog] = useState<"rename" | "delete" | null>(null);
  const closeDialog = () => setDialog(null);
  // Stage whose contents are being chosen.
  const [chosenStageId, setChosenStageId] = useState<string | null>(null);
  const chosenStage = stages.find(({ id }) => id === chosenStageId);
  const { createStage, isBusy, orderSections } = useStageRequests();
  const sectionIds = chapter.sections.map(({ id }) => id);
  const up = moveItem(sectionIds, section.id, -1);
  const down = moveItem(sectionIds, section.id, 1);
  const move = (order: string[] | null) => {
    if (order) orderSections(chapter.id, order).catch(toastError);
  };
  const [deleteSection] = useRequest<LecturerSectionDeleteMutation>(graphql`
    mutation LecturerSectionDeleteMutation($sectionId: UUID!) {
      mutateSection(sectionId: $sectionId) {
        deleteSection
      }
    }
  `);

  function handleDelete() {
    closeDialog();
    deleteSection({ sectionId: section.id }, (store) => {
      const record = store.get(chapter.id);
      const sections = record?.getLinkedRecords("sections");
      if (!record || !sections) return;
      record.setLinkedRecords(
        sections.filter((x) => x?.getDataID() !== section.id),
        "sections",
      );
    }).catch(toastError);
  }

  return (
    <ChapterSection
      title={section.name}
      menu={
        canEdit && (
          <ActionMenu
            label={`Actions for section ${section.name}`}
            actions={[
              {
                label: "Rename section",
                icon: <EditOutlined />,
                onClick: () => setDialog("rename"),
              },
              {
                label: "Move up",
                icon: <ArrowUpward />,
                disabled: !up || isBusy,
                onClick: () => move(up),
              },
              {
                label: "Move down",
                icon: <ArrowDownward />,
                disabled: !down || isBusy,
                onClick: () => move(down),
              },
              {
                label: "Delete section",
                icon: <DeleteOutlined />,
                danger: true,
                onClick: () => setDialog("delete"),
              },
            ]}
          />
        )
      }
    >
      {stages.length === 0 && (
        <p className="text-fg-muted">This section has no stages yet.</p>
      )}
      <StageItems>
        {stages.map((stage) => (
          <LecturerStage
            key={stage.id}
            canEdit={canEdit}
            chapter={chapter}
            stage={stage}
            stageIds={stages.map(({ id }) => id)}
            onChooseContents={() => setChosenStageId(stage.id)}
          />
        ))}
      </StageItems>
      {canEdit && (
        <Button
          startIcon={<Add />}
          // Not disabled meanwhile, since it would lose the focus.
          aria-busy={isBusy}
          onClick={() => {
            if (isBusy) return;
            createStage(section.id).then(setChosenStageId, toastError);
          }}
          sx={{ alignSelf: "flex-start", ml: -1.5 }}
        >
          Add stage
        </Button>
      )}

      {chosenStage && (
        <StageContentDialog
          key={chosenStage.id}
          chapter={chapter}
          stage={chosenStage}
          onClose={() => setChosenStageId(null)}
        />
      )}
      {dialog === "rename" && (
        <SectionDialog
          chapterId={chapter.id}
          section={section}
          onClose={closeDialog}
        />
      )}
      <ConfirmationDialog
        open={dialog === "delete"}
        title="Delete section"
        message={`Do you really want to delete the section “${section.name}” and its stages? The contents stay in the chapter.`}
        confirmText="Delete"
        severity="error"
        onConfirm={handleDelete}
        onCancel={closeDialog}
      />
    </ChapterSection>
  );
}
