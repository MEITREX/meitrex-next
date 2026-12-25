/** Says why the button of a form can't be pressed yet. */
export function MissingHint({
  missing,
}: {
  /** What is missing, with `false` for everything that is there. */
  missing: readonly (string | false)[];
}) {
  const names = missing.filter((name) => name !== false);
  return (
    <p className="mt-4 text-sm text-fg-muted empty:hidden" aria-live="polite">
      {names.length > 0 && `Still missing: ${names.join(", ")}.`}
    </p>
  );
}
