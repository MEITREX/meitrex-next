import { useIsWide } from "@/src/useIsWide";
import { Tab, Tabs, TextField } from "@mui/material";
import { useDeferredValue, useState } from "react";
import { Markdown } from "../Markdown";

/** Markdown on one side, the result on the other; tabs if it is narrow. */
export function StatementEditor({
  value,
  onChange,
}: {
  value: string;
  onChange: (value: string) => void;
}) {
  const isWide = useIsWide();
  const [tab, setTab] = useState<"write" | "preview">("write");
  const previewed = useDeferredValue(value);

  const editor = (
    <TextField
      multiline
      fullWidth
      minRows={14}
      maxRows={32}
      value={value}
      onChange={(event) => onChange(event.target.value)}
      placeholder={
        "# What to do\n\nImplement `sum` in **Calculator.java**.\n\n- a list\n- of steps"
      }
      slotProps={{
        htmlInput: { "aria-label": "Task, in Markdown", spellCheck: true },
        input: { sx: { fontFamily: "var(--mx-font-mono)" } },
      }}
    />
  );
  const preview = (
    <div
      aria-label="Preview"
      role="region"
      className="min-h-40 min-w-0 rounded-control border border-line-strong p-4"
    >
      {previewed.trim() ? (
        <Markdown>{previewed}</Markdown>
      ) : (
        <p className="text-fg-muted">The preview appears here.</p>
      )}
    </div>
  );

  return (
    <section
      aria-labelledby="statement-title"
      className="flex flex-col gap-3 border-t border-line pt-4"
    >
      <div className="sm:pl-4">
        <h2 id="statement-title" className="font-medium">
          Task
        </h2>
        <p className="text-sm text-fg-muted">
          Written in Markdown: headings, lists, tables, links, images and code.
          Students see it from the release date on.
        </p>
      </div>
      {isWide ? (
        <div className="grid grid-cols-2 items-start gap-4">
          {editor}
          {preview}
        </div>
      ) : (
        <>
          <Tabs
            value={tab}
            onChange={(_, next: typeof tab) => setTab(next)}
            aria-label="Task"
          >
            <Tab value="write" label="Write" />
            <Tab value="preview" label="Preview" />
          </Tabs>
          {tab === "write" ? editor : preview}
        </>
      )}
    </section>
  );
}
