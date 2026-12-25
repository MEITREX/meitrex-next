import { officeKind } from "@/components/office/officeKind";
import { usePathname, useRouter, useSearchParams } from "@/src/navigation";
import { useEffect, useEffectEvent, useState } from "react";
import { type DocumentVersion, versionsOf } from "./DocumentView";
import { isPlayable } from "./fileKind";
import type { MediaRecordData } from "./mediaContent";

/** Where the reader was in a file, kept until the browser tab is closed. */
export const lastPlace = {
  read(key: string): number | undefined {
    if (typeof window === "undefined") return undefined;
    const value = window.sessionStorage.getItem(`media-place:${key}`);
    return value === null ? undefined : Number(value);
  },
  save(key: string, place: number) {
    window.sessionStorage.setItem(`media-place:${key}`, String(place));
  },
};

/** Slides have the same numbers in a PDF; pages and sheets do not. */
const hasOwnPages = ({ name, contentType }: MediaRecordData) => {
  const kind = officeKind(name, contentType);
  return kind !== null && kind !== "pptx";
};

const pageKey = (record: MediaRecordData, version: DocumentVersion) =>
  hasOwnPages(record) ? `${record.id}:${version}` : record.id;

/** What to open to show a page of the PDF, or the slide it was made from. */
function versionWithPage(record: MediaRecordData) {
  const available = versionsOf(record);
  const version: DocumentVersion | undefined =
    hasOwnPages(record) && available.includes("pdf") ? "pdf" : available[0];
  // Without a PDF nobody knows where the page is in a Word or Excel file.
  const isKnown = version === "pdf" || !hasOwnPages(record);
  return { version, isKnown };
}

/** The number in a parameter of the address, or null. */
function numberIn(value: string | null, min: number) {
  const number = value ? Number(value) : NaN;
  return Number.isFinite(number) && number >= min ? number : null;
}

export type Seek = { recordId: string; seconds: number };

/**
 * Which files are open, and at which page or second. The address says it in
 * `selectedDocument` with `page` and `selectedVideo` with `videoPosition`; page
 * and second leave the address once they are used, so that the same link works
 * again after the reader has moved on.
 */
export function useMediaPlaces(records: readonly MediaRecordData[]) {
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();

  const players = records.filter(isPlayable);
  const documents = records.filter((record) => !isPlayable(record));
  const selected = (list: MediaRecordData[], parameter: string) =>
    list.find(({ id }) => id === searchParams.get(parameter)) ??
    list.find(({ id }) => id === searchParams.get("recordId")) ??
    list.at(0);
  const player = selected(players, "selectedVideo");
  const document = selected(documents, "selectedDocument");

  const [side, setSide] = useState<"player" | "document">(() =>
    !player ||
    (document && document.id === searchParams.get("selectedDocument")) ||
    (document && document.id === searchParams.get("recordId"))
      ? "document"
      : "player",
  );
  // Known from the start, because a viewer that opens at another page tells
  // that page, and it would be taken for a wish of the reader.
  const [first] = useState(() => {
    const page = numberIn(searchParams.get("page"), 1);
    if (!document || page === null) return {};
    const { version, isKnown } = versionWithPage(document);
    if (!version) return {};
    return {
      versions: { [document.id]: version },
      pages: isKnown ? { [pageKey(document, version)]: Math.floor(page) } : {},
    };
  });
  const [versions, setVersions] = useState<Record<string, DocumentVersion>>(
    first.versions ?? {},
  );
  const [pages, setPages] = useState<Record<string, number>>(first.pages ?? {});
  const [seek, setSeek] = useState<Seek | null>(null);

  function setParameters(changes: Record<string, string | null>) {
    const parameters = new URLSearchParams(searchParams.toString());
    for (const [name, value] of Object.entries(changes)) {
      if (value === null) parameters.delete(name);
      else parameters.set(name, value);
    }
    const query = parameters.toString();
    router.replace(query ? `${pathname}?${query}` : pathname);
  }

  function select(record: MediaRecordData) {
    setParameters({
      [isPlayable(record) ? "selectedVideo" : "selectedDocument"]: record.id,
    });
  }

  function setPage(
    record: MediaRecordData,
    version: DocumentVersion,
    page: number,
  ) {
    const key = pageKey(record, version);
    lastPlace.save(key, page);
    setPages((all) => ({ ...all, [key]: page }));
  }

  function showPage(record: MediaRecordData, page: number) {
    setSide("document");
    const { version, isKnown } = versionWithPage(record);
    if (!version) return;
    setVersions((all) => ({ ...all, [record.id]: version }));
    if (isKnown) setPage(record, version, page);
  }

  function showSecond(record: MediaRecordData, seconds: number) {
    setSide("player");
    setSeek({ recordId: record.id, seconds });
  }

  const followAddress = useEffectEvent(() => {
    const page = numberIn(searchParams.get("page"), 1);
    const seconds = numberIn(searchParams.get("videoPosition"), 0);
    if (document && page !== null) showPage(document, Math.floor(page));
    if (player && seconds !== null) showSecond(player, seconds);
    if (searchParams.has("page") || searchParams.has("videoPosition")) {
      setParameters({ page: null, videoPosition: null });
    }
  });
  useEffect(() => followAddress(), [searchParams]);

  const version = document
    ? (versions[document.id] ?? versionsOf(document)[0])
    : undefined;
  const key = document && version && pageKey(document, version);

  return {
    players,
    documents,
    player,
    document,
    side,
    setSide,
    select,
    seek,
    version,
    setVersion: (record: MediaRecordData, next: DocumentVersion) =>
      setVersions((all) => ({ ...all, [record.id]: next })),
    page: key ? (pages[key] ?? lastPlace.read(key)) : undefined,
    setPage,
    /** Whether the page numbers of the open version are those of segments. */
    hasSegmentPages:
      !!document && (version === "pdf" || !hasOwnPages(document)),
    /** Opens the page or second of a segment. */
    openPlace(record: MediaRecordData, place: number) {
      if (isPlayable(record)) {
        if (record.id !== player?.id) select(record);
        showSecond(record, place);
      } else {
        if (record.id !== document?.id) select(record);
        showPage(record, place);
      }
    },
  };
}
