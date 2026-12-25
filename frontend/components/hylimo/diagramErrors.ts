import type { RenderErrors } from "@hylimo/diagram";

const MAX_ERRORS = 3;

/** Says what is wrong with the code of a diagram, if anything is. */
export function describeErrors(errors: RenderErrors, source: string) {
  const lineAt = (offset: number) => source.slice(0, offset).split("\n").length;
  const found: { line?: number; message: string }[] = [
    // these texts name the line themselves
    ...errors.lexingErrors.map(({ message }) => ({ message })),
    ...errors.parserErrors.map(({ token, message }) => ({
      line: token.startLine,
      message,
    })),
    ...errors.interpreterErrors.map((error) => {
      const range = error.findFirstRange?.();
      return { line: range && lineAt(range[0]), message: error.message };
    }),
    ...errors.layoutErrors.map(({ message }) => ({
      message:
        message === "No diagram returned"
          ? "The code draws no diagram."
          : message,
    })),
  ];
  if (found.length === 0) return undefined;

  const texts = found
    .slice(0, MAX_ERRORS)
    // the parser reports no line at the end of the code
    .map(({ line, message }) => (line ? `Line ${line}: ${message}` : message));
  const rest = found.length - texts.length;
  return [...texts, ...(rest > 0 ? [`${rest} more`] : [])].join("\n");
}
