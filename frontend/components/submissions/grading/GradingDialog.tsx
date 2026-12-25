import { plural } from "@/components/assignment/shared/format";
import { useConfirmation } from "@/src/useConfirmation";
import { useIsWide } from "@/src/useIsWide";
import { NavigateBefore, NavigateNext } from "@mui/icons-material";
import { IconButton, Tab, Tabs } from "@mui/material";
import { useState } from "react";
import { DownloadButton, FileList } from "../files/FileList";
import { FileViewer } from "../files/FileViewer";
import { FullScreenDialog } from "@/components/assignment/shared/FullScreenDialog";
import type { SubmissionTask } from "../model";
import { GradingForm } from "./GradingForm";
import type { HandIn } from "./HandInList";

/**
 * One hand-in at a time. Wide screens show the file beside the form; on phones
 * the form comes first, and a file opens on top of it.
 */
export function GradingDialog({
  courseId,
  assessmentId,
  exerciseName,
  tasks,
  handIns,
  current,
  onSelect,
  onClose,
}: {
  courseId: string;
  assessmentId: string;
  exerciseName: string;
  tasks: readonly SubmissionTask[];
  /** In the order of the list, to go to the next one. */
  handIns: readonly HandIn[];
  current: HandIn;
  onSelect: (id: string) => void;
  onClose: () => void;
}) {
  const isWide = useIsWide();
  const confirm = useConfirmation();
  const [hasChanges, setHasChanges] = useState(false);

  const index = handIns.findIndex(({ id }) => id === current.id);
  const previous = handIns[index - 1];
  const next = handIns[index + 1];

  async function leave(action: () => void) {
    const mayLeave =
      !hasChanges ||
      (await confirm({
        title: "Leave without saving?",
        message: `The points for ${current.name} are not saved.`,
        confirmText: "Leave",
      }));
    if (!mayLeave) return;
    setHasChanges(false);
    action();
  }

  const form = (
    <GradingForm
      key={current.id}
      courseId={courseId}
      assessmentId={assessmentId}
      tasks={tasks}
      handIn={current}
      onHasChanges={setHasChanges}
    />
  );

  return (
    <FullScreenDialog
      title={current.name}
      subtitle={`${exerciseName}, ${index + 1} of ${plural(handIns.length, "hand-in")}`}
      onClose={() => leave(onClose)}
      actions={
        <>
          <IconButton
            aria-label="Previous hand-in"
            disabled={!previous}
            onClick={() => leave(() => onSelect(previous.id))}
          >
            <NavigateBefore />
          </IconButton>
          <IconButton
            aria-label="Next hand-in"
            disabled={!next}
            onClick={() => leave(() => onSelect(next.id))}
          >
            <NavigateNext />
          </IconButton>
        </>
      }
    >
      {isWide ? (
        <div className="grid h-full grid-cols-[minmax(0,1fr)_360px] grid-rows-[minmax(0,1fr)]">
          <FilePane key={current.id} files={current.files} />
          <div className="thin-scrollbar overflow-y-auto border-l border-line-strong p-5">
            {form}
          </div>
        </div>
      ) : (
        <div className="h-full overflow-y-auto p-4">
          <div className="mb-6">
            <h3 className="mb-2 text-base font-medium">Files</h3>
            {current.files.length > 0 ? (
              <FileList files={current.files} />
            ) : (
              <p className="text-fg-muted">No files were handed in.</p>
            )}
          </div>
          {form}
        </div>
      )}
    </FullScreenDialog>
  );
}

function FilePane({ files }: { files: HandIn["files"] }) {
  const [selectedId, setSelectedId] = useState(files[0]?.id);
  const selected = files.find(({ id }) => id === selectedId) ?? files[0];

  if (!selected) {
    return (
      <p className="self-center p-6 text-center text-fg-muted">
        No files were handed in.
      </p>
    );
  }
  return (
    <div className="flex min-h-0 min-w-0 flex-col">
      <div className="flex flex-none items-center border-b border-line pr-3">
        <Tabs
          value={selected.id}
          onChange={(_, id: string) => setSelectedId(id)}
          variant="scrollable"
          aria-label="Files"
          sx={{ flexGrow: 1, minWidth: 0 }}
        >
          {files.map(({ id, name }) => (
            <Tab key={id} value={id} label={name} />
          ))}
        </Tabs>
        {selected.downloadUrl && (
          <DownloadButton name={selected.name} url={selected.downloadUrl} />
        )}
      </div>
      <div className="min-h-0 grow">
        <FileViewer file={selected} />
      </div>
    </div>
  );
}
