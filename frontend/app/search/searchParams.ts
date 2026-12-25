export const DEFAULT_COUNT = 20;
export const MAX_COUNT = 100;

/** A search as it stands in the address of the search page. */
export type SearchInput = {
  query: string;
  count: number;
  courseIds: string[];
};

export function readSearch(params: URLSearchParams): SearchInput {
  const count = Number.parseInt(params.get("count") ?? "", 10);
  return {
    query: params.get("query")?.trim() ?? "",
    count: Number.isNaN(count) ? DEFAULT_COUNT : clampCount(count),
    courseIds: params.get("courses")?.split(",").filter(Boolean) ?? [],
  };
}

export function toSearchUrl({ query, count, courseIds }: SearchInput) {
  const params = new URLSearchParams({ query: query.trim() });
  if (count !== DEFAULT_COUNT) params.set("count", String(clampCount(count)));
  if (courseIds.length > 0) params.set("courses", courseIds.join(","));
  return `/search?${params}`;
}

function clampCount(count: number) {
  return Math.min(MAX_COUNT, Math.max(1, count));
}
