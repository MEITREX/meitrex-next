import { FullScreenDialog } from "@/components/assignment/shared/FullScreenDialog";
import { Fullscreen, InfoOutlined, LockOutlined } from "@mui/icons-material";
import { Button, Collapse } from "@mui/material";
import { type ReactNode, useState } from "react";
import MainHylimoEditor from "./MainHylimoEditor";

export type DiagramEditorProps = {
  title: string;
  value: string;
  onChange?: (value: string) => void;
  readOnly?: boolean;
  /** What to draw, to look it up in full screen. */
  info?: ReactNode;
  /** Must give the editor a height. */
  className?: string;
};

const ignore = () => {};

/** Editor in the page that can also fill the screen. */
export function DiagramEditor({
  title,
  value,
  onChange = ignore,
  readOnly = false,
  info,
  className = "h-[60vh] min-h-120",
}: DiagramEditorProps) {
  const [isFullScreen, setFullScreen] = useState(false);
  const [showsInfo, setShowsInfo] = useState(false);

  const editor = (
    <MainHylimoEditor
      initialValue={value}
      onChange={onChange}
      readOnly={readOnly}
    />
  );

  return (
    <div className="flex min-h-0 flex-col">
      <div className="mb-2 flex flex-none flex-wrap items-center gap-x-3 gap-y-1">
        <h3 className="text-base font-medium">{title}</h3>
        {readOnly && (
          <span className="flex items-center gap-1 text-[13px] text-fg-muted">
            <LockOutlined aria-hidden sx={{ fontSize: 16 }} />
            Read only
          </span>
        )}
        <Button
          startIcon={<Fullscreen />}
          onClick={() => setFullScreen(true)}
          sx={{ ml: "auto" }}
        >
          Full screen
        </Button>
      </div>
      <div
        className={`overflow-hidden rounded-box border border-line-strong ${className}`}
      >
        {!isFullScreen && editor}
      </div>
      {!readOnly && (
        <p className="mt-2 text-[13px] text-fg-muted">
          Classes without a position lie on top of each other. Drag them apart,
          or write a position after the class, for example{" "}
          <code>{"layout { pos = apos(400, 0) }"}</code>.
        </p>
      )}

      {isFullScreen && (
        <FullScreenDialog
          title={title}
          onClose={() => setFullScreen(false)}
          actions={
            info && (
              <Button
                startIcon={<InfoOutlined />}
                aria-expanded={showsInfo}
                onClick={() => setShowsInfo((old) => !old)}
              >
                Task
              </Button>
            )
          }
        >
          <div className="flex h-full flex-col">
            <Collapse in={showsInfo} unmountOnExit sx={{ flex: "none" }}>
              <div className="max-h-[40vh] overflow-y-auto border-b border-line-strong bg-surface-muted p-4">
                {info}
              </div>
            </Collapse>
            <div className="min-h-0 grow">{editor}</div>
          </div>
        </FullScreenDialog>
      )}
    </div>
  );
}
