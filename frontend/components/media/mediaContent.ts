import type { MediaViewerFragment$data } from "@/__generated__/MediaViewerFragment.graphql";

export type MediaRecordData = MediaViewerFragment$data["mediaRecords"][number];
export type Segment = MediaRecordData["segments"][number];
export type LinkedPlace = { record: MediaRecordData; segment: Segment };

/** For each segment the segments of other files that show the same. */
export function linkedPlaces(
  content: MediaViewerFragment$data,
): ReadonlyMap<string, LinkedPlace[]> {
  const places = new Map<string, LinkedPlace>();
  for (const record of content.mediaRecords) {
    for (const segment of record.segments) {
      places.set(segment.id, { record, segment });
    }
  }
  const links = new Map<string, LinkedPlace[]>();
  const add = (from: string, to: string) => {
    const place = places.get(to);
    if (place) links.set(from, [...(links.get(from) ?? []), place]);
  };
  for (const { segment1, segment2 } of content.segmentLinks) {
    add(segment1.id, segment2.id);
    add(segment2.id, segment1.id);
  }
  return links;
}
