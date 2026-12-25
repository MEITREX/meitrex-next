import { AppDialog } from "@/components/ui/AppDialog";
import { ChevronRight } from "@mui/icons-material";
import { Alert, ListItemButton, ListItemText } from "@mui/material";
import { useState } from "react";
import {
  type Chapter,
  type ChapterContent,
  chapterStages,
  contentName,
  type StageInfo,
} from "./stages";
import { useStageRequests } from "./useStageRequests";

/** Asks for the stage a content should go to. */
export function MoveContentDialog({
  chapter,
  content,
  from,
  onClose,
}: {
  chapter: Chapter;
  content: ChapterContent;
  /** The stage that holds the content now, if any. */
  from?: StageInfo;
  onClose: () => void;
}) {
  const { isBusy, moveContent } = useStageRequests();
  const [error, setError] = useState<string | null>(null);

  return (
    <AppDialog
      open
      title={from ? "Move to another stage" : "Add to a stage"}
      onClose={onClose}
      size="xs"
    >
      <p className="mb-2 text-fg-muted wrap-anywhere">
        Choose the stage for “{contentName(content)}”.
      </p>
      {error && <Alert severity="error">{error}</Alert>}
      <ul className="-mx-2">
        {chapterStages(chapter)
          .filter(({ id }) => id !== from?.id)
          .map((stage) => (
            <li key={stage.id}>
              <ListItemButton
                disabled={isBusy}
                onClick={() => {
                  setError(null);
                  moveContent(chapter.course.id, content.id, from, stage).then(
                    onClose,
                    (error: Error) => setError(error.message),
                  );
                }}
                sx={{ px: 1, borderRadius: 2 }}
              >
                <ListItemText
                  primary={stage.name}
                  sx={{ overflowWrap: "anywhere" }}
                />
                <ChevronRight className="text-fg-muted" />
              </ListItemButton>
            </li>
          ))}
      </ul>
    </AppDialog>
  );
}
