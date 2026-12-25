/**
 * A list from the store without holes. Relay leaves null in the place of a
 * content that was just deleted, although the types don't say so.
 */
export const existing = <T>(items: readonly (T | null | undefined)[]) =>
  items.filter((item): item is NonNullable<T> => item != null);
