/** Reads a number with a point or a comma; null if the text is not a number. */
export function parseNumber(text: string): number | null {
  const normalized = text.trim().replace(/[−–]/, "-").replace(",", ".");
  if (!/^[+-]?(\d+\.?\d*|\.\d+)(e[+-]?\d+)?$/i.test(normalized)) return null;
  const number = Number(normalized);
  return Number.isFinite(number) ? number : null;
}
