import { formatClock } from "@/components/media/format";
import type { Citation, Source } from "./tutorApi";

/** One cited page or passage, with everything the answer uses it for. */
export type CitedSource = {
  /** The n of [Sn]. It stays the same in the whole chat. */
  number: number;
  /** What readers see: 1 for the first source of an answer. */
  label: number;
  source: Source | null;
  uses: Citation[];
};

export function groupBySource(citations: readonly Citation[]): CitedSource[] {
  const groups = new Map<number, CitedSource>();
  for (const citation of [...citations].sort((a, b) => a.ordinal - b.ordinal)) {
    const { number, source } = citation;
    const group = groups.get(number) ?? {
      number,
      label: groups.size + 1,
      source: source ?? null,
      uses: [],
    };
    group.uses.push(citation);
    groups.set(number, group);
  }
  return [...groups.values()];
}

/** For example "page 14" or "06:32". */
export function placeOf({ pageNumber, startSeconds }: Source) {
  if (pageNumber != null) return `page ${pageNumber}`;
  return startSeconds != null ? formatClock(startSeconds) : "";
}

/**
 * The media page, opened at the page or second; null if the course is unknown.
 * `chatCourseId` is that of the chat, whose sources all belong to it.
 */
export function sourceHref(source: Source, chatCourseId: string | null) {
  const courseId = source.courseId ?? chatCourseId;
  if (!courseId) return null;
  const { contentId, mediaRecordId, pageNumber, startSeconds } = source;
  const place: Record<string, string> =
    startSeconds != null
      ? {
          selectedVideo: mediaRecordId,
          videoPosition: String(Math.floor(startSeconds)),
        }
      : { selectedDocument: mediaRecordId, page: String(pageNumber ?? 1) };
  return `/courses/${courseId}/media/${contentId}?${new URLSearchParams(place)}`;
}

export type SourceState = "supported" | "partial" | "unsupported" | "unchecked";

/** The worst verdict counts. */
export function stateOf(uses: readonly Citation[]): SourceState {
  const has = (verdict: Citation["verdict"]) =>
    uses.some((use) => use.verdict === verdict);
  if (has("UNSUPPORTED")) return "unsupported";
  if (has("PARTIAL")) return "partial";
  return uses.length > 0 && uses.every((use) => use.verdict === "SUPPORTED")
    ? "supported"
    : "unchecked";
}

/** Finds markers such as [S3] and [S3, S7], like Citations.kt on the server. */
export const MARKER =
  /[[【]\s*S\s?\d{1,3}(?:\s*[,;]\s*S?\s?\d{1,3})*\s*[\]】]/g;

export function numbersIn(marker: string) {
  return [...marker.matchAll(/\d{1,3}/g)].map(([number]) => Number(number));
}
