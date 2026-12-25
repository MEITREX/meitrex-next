import { AppDialog } from "@/components/ui/AppDialog";
import { NotesRounded } from "@mui/icons-material";
import { IconButton } from "@mui/material";
import { useState } from "react";

/** Opens the generated summaries of the files in a content. */
export function MediaSummaryButton({
  contentName,
  records,
}: {
  contentName: string;
  records: readonly {
    readonly id: string;
    readonly name: string;
    readonly summary: readonly string[];
  }[];
}) {
  const [isOpen, setIsOpen] = useState(false);
  const summarised = records.filter(({ summary }) => summary.length > 0);
  if (summarised.length === 0) return null;

  return (
    <>
      <IconButton
        aria-label={`Summary of ${contentName}`}
        onClick={() => setIsOpen(true)}
      >
        <NotesRounded />
      </IconButton>
      <AppDialog
        open={isOpen}
        title={`Summary of ${contentName}`}
        onClose={() => setIsOpen(false)}
      >
        <div className="flex flex-col gap-4">
          {summarised.map(({ id, name, summary }) => (
            <section key={id}>
              <h3 className="mb-1 font-medium wrap-anywhere">{name}</h3>
              {summary.map((line, index) => (
                <p key={index} className="wrap-anywhere whitespace-pre-line">
                  {line}
                </p>
              ))}
            </section>
          ))}
          <p className="text-[13px] text-fg-muted">
            Summaries are generated automatically and may contain mistakes.
          </p>
        </div>
      </AppDialog>
    </>
  );
}
