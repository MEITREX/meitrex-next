import { NoMaxWidthTooltip } from "@/components/search/SearchResultItem";
import { Card } from "@/components/ui/Card";
import { DescriptionOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import { memo } from "react";
import { formatClock } from "./format";
import type { LinkedPlace, MediaRecordData, Segment } from "./mediaContent";
import { SimilarButton } from "./SimilarButton";

type OpenPlace = (record: MediaRecordData, place: number) => void;

/** What the video shows right now, with everything that belongs to it. */
export function CurrentSegment({
  segment,
  progress,
  links,
  onOpenPlace,
}: {
  segment: Segment;
  /** From 0 to 1. */
  progress: number;
  links: LinkedPlace[] | undefined;
  onOpenPlace: OpenPlace;
}) {
  return (
    <Card muted as="section" className="relative overflow-hidden">
      <div className="flex items-start gap-3">
        <Picture segment={segment} />
        <div className="min-w-0 grow">
          <h3 className="font-medium wrap-anywhere">
            {segment.title || "Playing now"}
          </h3>
          <p className="max-h-32 overflow-y-auto text-sm wrap-anywhere text-fg-muted">
            {formatClock(segment.startTime ?? 0)} {segment.transcript}
          </p>
        </div>
      </div>
      <div className="mt-1 flex flex-wrap">
        <LinkedPages links={links} onOpenPlace={onOpenPlace} />
        <SimilarButton segmentId={segment.id} />
      </div>
      <div
        aria-hidden
        className="absolute bottom-0 left-0 h-1 bg-primary"
        style={{ width: `${Math.min(1, progress) * 100}%` }}
      />
    </Card>
  );
}

/** The transcript with a button for each part. */
export const SegmentList = memo(function SegmentList({
  groups,
  currentId,
  links,
  onJump,
  onOpenPlace,
}: {
  groups: { title: string; segments: Segment[] }[];
  currentId: string | undefined;
  links: ReadonlyMap<string, LinkedPlace[]>;
  onJump: (seconds: number) => void;
  onOpenPlace: OpenPlace;
}) {
  return (
    <section aria-label="Transcript" className="mt-2 flex flex-col gap-3">
      {groups.map(({ title, segments }) => (
        <div
          key={segments[0].id}
          className="min-w-0 overflow-hidden rounded-box border border-line-strong"
        >
          {title && (
            <h3 className="border-b border-line px-3 py-2 font-medium wrap-anywhere">
              {title}
            </h3>
          )}
          <ul className="divide-y divide-line">
            {segments.map((segment) => (
              <li
                key={segment.id}
                className={`flex flex-wrap items-center gap-x-2 px-2 py-1 ${
                  segment.id === currentId ? "bg-primary-soft" : ""
                }`}
              >
                <Picture segment={segment} />
                <button
                  type="button"
                  aria-current={segment.id === currentId ? "true" : undefined}
                  onClick={() => onJump(segment.startTime ?? 0)}
                  className="min-h-tap min-w-0 flex-1 basis-40 rounded-control px-1.5 py-1 text-left hover:bg-surface-hover"
                >
                  <span className="line-clamp-2 text-sm wrap-anywhere">
                    <span className="font-medium text-primary">
                      {formatClock(segment.startTime ?? 0)}
                    </span>{" "}
                    {segment.transcript}
                  </span>
                </button>
                <LinkedPages
                  links={links.get(segment.id)}
                  onOpenPlace={onOpenPlace}
                />
              </li>
            ))}
          </ul>
        </div>
      ))}
    </section>
  );
});

/** A small picture of the video; a large one appears next to the mouse. */
function Picture({ segment: { thumbnail } }: { segment: Segment }) {
  if (!thumbnail) return null;
  return (
    <NoMaxWidthTooltip
      placement="right"
      title={
        <img
          alt=""
          src={thumbnail}
          className="max-h-[50vh] max-w-[40vw] object-contain"
        />
      }
    >
      <img
        alt=""
        loading="lazy"
        src={thumbnail}
        className="h-12 w-20 flex-none rounded-sm object-contain"
      />
    </NoMaxWidthTooltip>
  );
}

function LinkedPages({
  links = [],
  onOpenPlace,
}: {
  links?: LinkedPlace[];
  onOpenPlace: OpenPlace;
}) {
  return links
    .filter(({ segment }) => segment.page != null)
    .map(({ record, segment }) => {
      const page = (segment.page ?? 0) + 1;
      return (
        <Button
          key={segment.id}
          size="small"
          title={record.name}
          startIcon={<DescriptionOutlined />}
          onClick={() => onOpenPlace(record, page)}
        >
          Page {page}
        </Button>
      );
    });
}
