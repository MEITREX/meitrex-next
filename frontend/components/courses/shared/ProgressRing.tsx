import { CheckRounded } from "@mui/icons-material";

const RADIUS = 21;
const LENGTH = 2 * Math.PI * RADIUS;

/** Ring that fills with the progress in percent; a check mark at 100. */
export function ProgressRing({ value }: { value: number }) {
  const percent = Math.min(100, Math.max(0, Math.round(value)));
  return (
    <span
      role="img"
      aria-label={`${percent}% done`}
      className="relative flex size-12 flex-none items-center justify-center"
    >
      <svg
        aria-hidden
        viewBox="0 0 48 48"
        className="absolute inset-0 -rotate-90"
        fill="none"
        strokeWidth="5"
      >
        <circle cx="24" cy="24" r={RADIUS} stroke="var(--mx-line-strong)" />
        {percent > 0 && (
          <circle
            cx="24"
            cy="24"
            r={RADIUS}
            stroke={percent === 100 ? "var(--mx-success)" : "var(--mx-primary)"}
            strokeDasharray={`${(LENGTH * percent) / 100} ${LENGTH}`}
          />
        )}
      </svg>
      {percent === 100 ? (
        <CheckRounded color="success" />
      ) : (
        <span aria-hidden className="relative text-xs font-bold">
          {percent}%
        </span>
      )}
    </span>
  );
}
