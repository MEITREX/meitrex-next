/** Hexagon whose outline fills with the value in percent. */
export function SkillBadge({
  value,
  colour = "var(--mx-primary)",
}: {
  value: number;
  /** CSS colour of the outline. */
  colour?: string;
}) {
  const percent = Math.min(100, Math.max(0, Math.round(value)));
  const outline = "M26 3 47 15v26L26 53 5 41V15Z";
  return (
    <span className="relative flex h-14 w-13 flex-none items-center justify-center">
      <svg
        aria-hidden
        viewBox="0 0 52 56"
        className="absolute inset-0"
        fill="none"
        strokeWidth="5"
        strokeLinejoin="round"
      >
        <path d={outline} stroke="var(--mx-line-strong)" />
        {percent > 0 && (
          <path
            d={outline}
            stroke={colour}
            pathLength="100"
            strokeDasharray={`${percent} 100`}
          />
        )}
      </svg>
      <span className="relative text-[13px] font-bold">{percent}%</span>
    </span>
  );
}
