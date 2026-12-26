import type { TestVisibility } from "@/__generated__/TestCaseEditorFragment.graphql";
import { Card } from "@/components/ui/Card";
import { Alert, MenuItem, TextField } from "@mui/material";
import { plural } from "../format";

/** Input fields of one test. The weight stays text while it is typed. */
export type Draft = {
  displayName: string;
  weight: string;
  visibility: TestVisibility;
  itemId: string | null;
};

/** Skills of the exercise that a test can count for. */
export type ItemOption = { id: string; label: string };

const VISIBILITIES = [
  {
    value: "ALWAYS",
    label: "Always",
    text: "Students see the result after every push.",
  },
  {
    value: "AFTER_DUE_DATE",
    label: "After the due date",
    text: "Counts, but students see only that it exists until the due date has passed for everybody.",
  },
  {
    value: "NEVER",
    label: "Never",
    text: "Only staff see the result, and it gives no points.",
  },
] as const;

/** Null if the text is not a weight. */
export function parseWeight({ weight: text }: Draft) {
  const weight = Number(text.replace(",", "."));
  return text.trim() && Number.isFinite(weight) && weight >= 0 ? weight : null;
}

export function TestCaseRow({
  name,
  draft,
  share,
  hasDueDate,
  isHeldBack,
  warning,
  items,
  isReadOnly,
  onChange,
}: {
  name: string;
  draft: Draft;
  /** Points that the test gives with the weights on the page. */
  share: number;
  hasDueDate: boolean;
  /** It runs only after the due date, so it can't be shown before. */
  isHeldBack: boolean;
  warning: string | null;
  items: ItemOption[];
  isReadOnly: boolean;
  onChange: (draft: Draft) => void;
}) {
  return (
    <Card as="li">
      <div className="mb-3 flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
        <h3 className="min-w-0 font-mono text-sm font-medium wrap-anywhere">
          {name}
        </h3>
        <span className="text-sm whitespace-nowrap text-fg-muted">
          gives {plural(share, "point")}
        </span>
      </div>
      <div
        className={`grid gap-3 ${
          items.length > 0
            ? "sm:grid-cols-2 xl:grid-cols-[2fr_1fr_2fr_2fr]"
            : "sm:grid-cols-[2fr_1fr_2fr]"
        }`}
      >
        <TextField
          size="small"
          label="Name for students"
          placeholder={name}
          value={draft.displayName}
          disabled={isReadOnly}
          onChange={(event) =>
            onChange({ ...draft, displayName: event.target.value })
          }
          slotProps={{ inputLabel: { shrink: true } }}
        />
        <TextField
          size="small"
          label="Weight"
          value={draft.weight}
          disabled={isReadOnly}
          error={parseWeight(draft) === null}
          helperText={
            parseWeight(draft) === null ? "A number from 0" : undefined
          }
          onChange={(event) =>
            onChange({ ...draft, weight: event.target.value })
          }
          slotProps={{ htmlInput: { inputMode: "decimal" } }}
        />
        <TextField
          select
          size="small"
          label="Results are shown"
          value={draft.visibility}
          disabled={isReadOnly}
          helperText={
            VISIBILITIES.find(({ value }) => value === draft.visibility)?.text
          }
          onChange={(event) =>
            onChange({
              ...draft,
              visibility: event.target.value as TestVisibility,
            })
          }
        >
          {VISIBILITIES.map(({ value, label }) => (
            <MenuItem
              key={value}
              value={value}
              disabled={
                (value === "AFTER_DUE_DATE" && !hasDueDate) ||
                (value === "ALWAYS" && isHeldBack)
              }
            >
              {label}
              {value === "AFTER_DUE_DATE" &&
                !hasDueDate &&
                " (needs a due date)"}
              {value === "ALWAYS" && isHeldBack && " (runs only later)"}
            </MenuItem>
          ))}
        </TextField>
        {items.length > 0 && (
          <TextField
            select
            size="small"
            label="Counts for the skills"
            value={draft.itemId ?? ""}
            disabled={isReadOnly}
            onChange={(event) =>
              onChange({ ...draft, itemId: event.target.value || null })
            }
            slotProps={{
              select: { displayEmpty: true },
              inputLabel: { shrink: true },
            }}
          >
            <MenuItem value="">None</MenuItem>
            {items.map((item) => (
              <MenuItem
                key={item.id}
                value={item.id}
                sx={{ whiteSpace: "normal" }}
              >
                {item.label}
              </MenuItem>
            ))}
          </TextField>
        )}
      </div>
      {warning && (
        <Alert severity="warning" role="note" sx={{ mt: 1.5 }}>
          {warning}
        </Alert>
      )}
    </Card>
  );
}
