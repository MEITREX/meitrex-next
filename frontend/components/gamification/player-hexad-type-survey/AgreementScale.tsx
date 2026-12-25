import { ErrorOutlined } from "@mui/icons-material";
import { useId } from "react";

const LEVELS = [1, 2, 3, 4, 5, 6, 7];
const LOWEST = "Strongly disagree";
const HIGHEST = "Strongly agree";

/** A statement and how much one agrees with it, from 1 to 7. */
export function AgreementScale({
  statement,
  value,
  isMissing,
  onChange,
}: {
  statement: string;
  value?: number;
  /** Says that an answer is needed. */
  isMissing: boolean;
  onChange: (agreement: number) => void;
}) {
  const id = useId();

  return (
    <fieldset
      aria-describedby={isMissing ? `${id}-error` : undefined}
      className="m-0 min-w-0 border-0 p-0"
    >
      <legend className="mb-2 p-0 font-medium">{statement}</legend>
      <div className="grid grid-cols-7 gap-1 sm:gap-2">
        {LEVELS.map((level) => (
          <label
            key={level}
            className={`relative flex min-h-tap cursor-pointer items-center justify-center rounded-control border tabular-nums has-focus-visible:outline-2 has-focus-visible:outline-offset-1 has-focus-visible:outline-focus ${
              level === value
                ? "border-primary bg-primary font-medium text-on-primary"
                : "border-line-control hover:bg-surface-hover"
            }`}
          >
            <input
              type="radio"
              name={id}
              checked={level === value}
              onChange={() => onChange(level)}
              aria-label={levelName(level)}
              className="sr-only"
            />
            <span aria-hidden>{level}</span>
          </label>
        ))}
      </div>
      <div
        aria-hidden
        className="mt-1 flex justify-between text-[13px]/[18px] text-fg-muted"
      >
        <span>{LOWEST}</span>
        <span>{HIGHEST}</span>
      </div>
      {isMissing && (
        <p
          id={`${id}-error`}
          className="mt-1 flex items-center gap-1 text-sm text-error"
        >
          <ErrorOutlined sx={{ fontSize: 18 }} />
          Please choose a number.
        </p>
      )}
    </fieldset>
  );
}

function levelName(level: number) {
  if (level === LEVELS[0]) return `${level}, ${LOWEST.toLowerCase()}`;
  if (level === LEVELS.length) return `${level}, ${HIGHEST.toLowerCase()}`;
  return String(level);
}
