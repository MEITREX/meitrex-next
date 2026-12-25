import { ArticleOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import { useCopy } from "../useCopy";
import { Foldable } from "./TestList";

export function BuildLog({
  log,
  isOpenAtFirst,
  forStaff,
}: {
  log: string | null | undefined;
  isOpenAtFirst: boolean;
  forStaff: boolean;
}) {
  const { copied, copy } = useCopy();
  if (!log?.trim()) {
    return (
      <p className="text-sm text-fg-muted">
        {forStaff
          ? "There is no build log. Old logs are deleted."
          : "There is no build log for this hand-in."}
      </p>
    );
  }
  return (
    <Foldable
      isOpenAtFirst={isOpenAtFirst}
      summary={
        <>
          <ArticleOutlined fontSize="small" className="text-fg-muted" />
          Build log
          {forStaff && (
            <span className="text-sm text-fg-muted">
              complete, students may see less
            </span>
          )}
        </>
      }
    >
      <pre
        tabIndex={0}
        aria-label="Build log"
        className="max-h-[60vh] overflow-auto rounded-control bg-surface-muted p-3 font-mono text-[13px]/5"
      >
        {log}
      </pre>
      <Button
        variant="outlined"
        color="inherit"
        sx={{ alignSelf: "flex-start" }}
        onClick={() => copy("log", log)}
      >
        {copied === "log" ? "Copied" : "Copy log"}
      </Button>
    </Foldable>
  );
}
