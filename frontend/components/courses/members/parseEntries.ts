const UUID = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i;

/**
 * User names, e-mail addresses and ids from a pasted text. Of "Ada Lovelace
 * <ada@example.org>" only the address counts: a part of the name could be the
 * user name of somebody else. Of a link to a profile only the id counts.
 */
export function parseEntries(text: string): string[] {
  const entries = text.split("\n").flatMap((line) => {
    const addresses = [...line.matchAll(/<\s*([^<>\s]+@[^<>\s]+)\s*>/g)];
    return addresses.length > 0
      ? addresses.map(([, address]) => address)
      : line.split(/[\s,;]+/).filter(Boolean);
  });
  const unique = new Map(
    entries
      .map((entry) => (entry.includes("/") && entry.match(UUID)?.[0]) || entry)
      .map((entry) => [entry.toLowerCase(), entry]),
  );
  return [...unique.values()];
}
