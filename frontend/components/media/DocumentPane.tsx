import { PlayArrowOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import { useMemo } from "react";
import { type DocumentVersion, DocumentView } from "./DocumentView";
import { DownloadButton } from "./DownloadButton";
import { ImageFile, MissingFile, UnviewableFile } from "./FileFallback";
import { fileKind } from "./fileKind";
import { formatClock } from "./format";
import type { LinkedPlace, MediaRecordData } from "./mediaContent";
import { RecordPicker } from "./RecordPicker";
import { SimilarButton } from "./SimilarButton";
import { UnderstoodButton } from "./UnderstoodButton";

/** Documents and pictures, with links to the video for the open page. */
export function DocumentPane({
  record,
  records,
  version,
  onVersionChange,
  page,
  onPageChange,
  hasSegmentPages,
  links,
  onSelect,
  onOpenPlace,
  onRefresh,
}: {
  record: MediaRecordData;
  /** All files to choose from. */
  records: readonly MediaRecordData[];
  version: DocumentVersion | undefined;
  onVersionChange: (version: DocumentVersion) => void;
  page: number | undefined;
  onPageChange: (page: number) => void;
  /** Whether the numbers of pages are those of the segments. */
  hasSegmentPages: boolean;
  links: ReadonlyMap<string, LinkedPlace[]>;
  onSelect: (record: MediaRecordData) => void;
  onOpenPlace: (record: MediaRecordData, place: number) => void;
  onRefresh: () => void;
}) {
  const kind = fileKind(record);
  // The server counts pages from 0.
  const thumbnails = useMemo(
    () =>
      new Map(
        record.segments.flatMap(({ page, thumbnail }) =>
          page != null && thumbnail ? [[page + 1, thumbnail]] : [],
        ),
      ),
    [record.segments],
  );
  const segments =
    kind === "document" && hasSegmentPages
      ? record.segments.filter((segment) => segment.page === (page ?? 1) - 1)
      : [];
  const videoPlaces = segments.flatMap(({ id }) => links.get(id) ?? []);

  return (
    <div className="flex min-w-0 flex-col gap-3">
      <RecordPicker
        label="Document"
        record={record}
        records={records}
        onSelect={onSelect}
      />
      {kind === "document" && version ? (
        <DocumentView
          file={record}
          version={version}
          onVersionChange={onVersionChange}
          page={page}
          onPageChange={onPageChange}
          onRetry={onRefresh}
          thumbnails={thumbnails}
        />
      ) : kind === "image" ? (
        <ImageFile file={record} />
      ) : kind === "missing" ? (
        <MissingFile name={record.name} />
      ) : (
        <UnviewableFile file={record} />
      )}
      {segments.length > 0 && (
        <div className="flex flex-wrap items-center gap-x-2 text-sm">
          {videoPlaces.length > 0 && (
            <span className="text-fg-muted">This page in the video:</span>
          )}
          {videoPlaces.map(({ record: video, segment }) => (
            <Button
              key={segment.id}
              size="small"
              startIcon={<PlayArrowOutlined />}
              onClick={() => onOpenPlace(video, segment.startTime ?? 0)}
            >
              {formatClock(segment.startTime ?? 0)}
            </Button>
          ))}
          <SimilarButton segmentId={segments[0].id} />
        </div>
      )}
      {kind !== "missing" && (
        <div className="flex flex-wrap gap-2">
          <UnderstoodButton _record={record} />
          {kind !== "other" && <DownloadButton file={record} />}
        </div>
      )}
    </div>
  );
}
