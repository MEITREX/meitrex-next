import {
  Button,
  Checkbox,
  FormControlLabel,
  FormGroup,
  MenuItem,
  Switch,
  TextField,
} from "@mui/material";
import { type FormEvent, type ReactNode, useState } from "react";
import {
  formatNumber,
  humanize,
  isSameValue,
  type Setting,
  type SettingValue,
} from "./catalogue";

type ControlProps = {
  setting: Setting;
  /** Ids of the elements that name and describe the setting. */
  labelledBy: string;
  describedBy: string;
  disabled: boolean;
  isSaving: boolean;
  /** The user has started to change a value that is saved with a button. */
  onEdit: () => void;
  onSave: (value: SettingValue) => void;
};

/** Texts that need more room than one line. */
const LONG_TEXTS = /instructions$|\.fallback$/;
const LARGEST_INTEGER = 2 ** 31 - 1;

export function SettingControl(props: ControlProps) {
  const { type, value } = props.setting;
  // A new key drops the draft when the stored value changes.
  const key = JSON.stringify(value);
  switch (type) {
    case "BOOLEAN":
      return <SwitchControl {...props} />;
    case "CHOICE":
      return <ChoiceControl {...props} />;
    case "MULTI_CHOICE":
      return <ListControl key={key} {...props} />;
    default:
      return <TextControl key={key} {...props} />;
  }
}

function SwitchControl({
  setting,
  labelledBy,
  describedBy,
  disabled,
  isSaving,
  onSave,
}: ControlProps) {
  return (
    <Switch
      checked={setting.value === true}
      disabled={disabled}
      onChange={(_, checked) => !isSaving && onSave(checked)}
      slotProps={{
        input: {
          "aria-labelledby": labelledBy,
          "aria-describedby": describedBy,
        },
      }}
    />
  );
}

function ChoiceControl({
  setting,
  labelledBy,
  describedBy,
  disabled,
  isSaving,
  onSave,
}: ControlProps) {
  return (
    <TextField
      select
      fullWidth
      size="small"
      value={setting.value}
      disabled={disabled}
      onChange={(event) => !isSaving && onSave(event.target.value)}
      slotProps={{
        select: {
          SelectDisplayProps: {
            "aria-labelledby": labelledBy,
            "aria-describedby": describedBy,
          },
        },
      }}
    >
      {setting.options.map((option) => (
        <MenuItem key={option} value={option}>
          {humanize(option)}
        </MenuItem>
      ))}
    </TextField>
  );
}

function ListControl({
  setting,
  labelledBy,
  describedBy,
  disabled,
  isSaving,
  onEdit,
  onSave,
}: ControlProps) {
  const stored = setting.value as readonly string[];
  const [draft, setDraft] = useState(stored);

  return (
    <DraftForm
      isChanged={!isSameValue(draft, stored)}
      isSaving={isSaving}
      onSave={() => onSave(draft)}
      onCancel={() => setDraft(stored)}
    >
      <FormGroup
        role="group"
        aria-labelledby={labelledBy}
        aria-describedby={describedBy}
        sx={{
          display: "grid",
          gridTemplateColumns: "repeat(auto-fill, minmax(150px, 1fr))",
        }}
      >
        {setting.options.map((option) => (
          <FormControlLabel
            key={option}
            label={humanize(option)}
            disabled={disabled}
            sx={{ minHeight: "var(--mx-tap)", mr: 0 }}
            control={
              <Checkbox
                checked={draft.includes(option)}
                onChange={(_, checked) => {
                  onEdit();
                  setDraft(
                    setting.options.filter((other) =>
                      other === option ? checked : draft.includes(other),
                    ),
                  );
                }}
              />
            }
          />
        ))}
      </FormGroup>
    </DraftForm>
  );
}

/** Numbers and texts: saved with a button, since every key is a change. */
function TextControl({
  setting,
  labelledBy,
  describedBy,
  disabled,
  isSaving,
  onEdit,
  onSave,
}: ControlProps) {
  const { key, type } = setting;
  const stored =
    type === "INTEGER"
      ? formatNumber(setting.value as number)
      : String(setting.value);
  const [draft, setDraft] = useState(stored);

  const isNumber = type !== "TEXT";
  const isLong = !isNumber && (LONG_TEXTS.test(key) || /.{80}|\n/.test(stored));
  const isChanged =
    draft !== stored &&
    !(isNumber && parseNumber(draft, type) === setting.value);
  const problem = isChanged
    ? isNumber
      ? findNumberProblem(draft, setting)
      : findTextProblem(draft, setting)
    : undefined;

  return (
    <DraftForm
      isChanged={isChanged}
      isSaving={isSaving}
      canSave={!problem}
      onSave={() => onSave(isNumber ? parseNumber(draft, type) : draft)}
      onCancel={() => setDraft(stored)}
    >
      <TextField
        size="small"
        fullWidth
        multiline={isLong}
        minRows={isLong ? 3 : undefined}
        maxRows={isLong ? 12 : undefined}
        value={draft}
        disabled={disabled}
        error={Boolean(problem)}
        helperText={
          problem ?? (isNumber && describeNumber(draft, setting, !disabled))
        }
        onChange={(event) => {
          onEdit();
          setDraft(event.target.value);
        }}
        sx={
          isNumber ? { "& .MuiInputBase-root": { maxWidth: 220 } } : undefined
        }
        slotProps={{
          htmlInput: {
            "aria-labelledby": labelledBy,
            "aria-describedby": describedBy,
            inputMode: isNumber
              ? type === "INTEGER"
                ? "numeric"
                : "decimal"
              : undefined,
            autoComplete: "off",
            spellCheck: isLong,
          },
        }}
      />
    </DraftForm>
  );
}

function DraftForm({
  isChanged,
  isSaving,
  canSave = true,
  onSave,
  onCancel,
  children,
}: {
  isChanged: boolean;
  isSaving: boolean;
  canSave?: boolean;
  onSave: () => void;
  onCancel: () => void;
  children: ReactNode;
}) {
  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (isChanged && canSave && !isSaving) onSave();
  };

  return (
    <form noValidate onSubmit={submit} className="flex flex-col gap-2">
      {children}
      {isChanged && (
        <div className="flex flex-wrap gap-2">
          <Button
            type="submit"
            size="small"
            variant="contained"
            disabled={!canSave}
            loading={isSaving}
          >
            Save
          </Button>
          <Button
            size="small"
            variant="outlined"
            color="inherit"
            disabled={isSaving}
            onClick={onCancel}
          >
            Cancel
          </Button>
        </div>
      )}
    </form>
  );
}

type Limits = Pick<
  Setting,
  "type" | "minimum" | "maximum" | "zeroMeansNoLimit"
>;

/** Below the field: what 0 means, a large number in words, and the range for those who can change it. */
function describeNumber(text: string, limits: Limits, withRange: boolean) {
  const value = parseNumber(text, limits.type);
  if (value === 0 && limits.zeroMeansNoLimit) return "0: no limit";
  const words = value >= 1_000_000 ? inWords.format(value) : "";
  const range = withRange ? capitalize(describeRange(limits)) : "";
  return [words, range].filter(Boolean).join(". ");
}

/** "100 million" */
const inWords = new Intl.NumberFormat("en", {
  notation: "compact",
  compactDisplay: "long",
  maximumFractionDigits: 3,
});

/** NaN if the text is no number. */
function parseNumber(text: string, type: Setting["type"]) {
  const digits = text.replace(/\s/g, "");
  // We show 1,000,000, and many people here type 1.000.000.
  if (type === "INTEGER" && /^\d{1,3}([.,]\d{3})+$/.test(digits)) {
    return Number(digits.replace(/[.,]/g, ""));
  }
  const normalized = digits.replace(",", ".");
  return /^-?\d+(\.\d+)?$/.test(normalized) ? Number(normalized) : NaN;
}

function findNumberProblem(text: string, limits: Limits) {
  const value = parseNumber(text, limits.type);
  if (value === 0 && limits.zeroMeansNoLimit) return undefined;
  const isInteger = limits.type === "INTEGER";
  // The server keeps whole numbers in 32 bits, even if it names no limit.
  const maximum = limits.maximum ?? (isInteger ? LARGEST_INTEGER : null);
  const isTooLarge = maximum !== null && value > maximum;
  const isValid =
    value >= (limits.minimum ?? -Infinity) &&
    !isTooLarge &&
    (!isInteger || Number.isInteger(value));
  if (isValid) return undefined;

  const range = describeRange(isTooLarge ? { ...limits, maximum } : limits);
  return `Enter a ${isInteger ? "whole number" : "number"}${range && `, ${range}`}.`;
}

/** "from 1 to 1,000", "at least 0", or nothing without limits. */
function describeRange({
  minimum,
  maximum,
  zeroMeansNoLimit,
}: Omit<Limits, "type">) {
  if (minimum != null && maximum != null) {
    const range = `from ${formatNumber(minimum)} to ${formatNumber(maximum)}`;
    return zeroMeansNoLimit ? `${range}, or 0 for no limit` : range;
  }
  if (minimum != null) return `at least ${formatNumber(minimum)}`;
  if (maximum != null) return `at most ${formatNumber(maximum)}`;
  return "";
}

function capitalize(text: string) {
  return text.charAt(0).toUpperCase() + text.slice(1);
}

function findTextProblem(text: string, { maxLength }: Setting) {
  if (maxLength == null || text.length <= maxLength) return undefined;
  return `At most ${formatNumber(maxLength)} characters are allowed. This text has ${formatNumber(text.length)}.`;
}
