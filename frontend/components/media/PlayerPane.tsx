import type { MediaPlayerInstance } from "@vidstack/react";
import { useEffect, useMemo, useRef, useState } from "react";
import { DownloadButton } from "./DownloadButton";
import { MissingFile } from "./FileFallback";
import type { LinkedPlace, MediaRecordData, Segment } from "./mediaContent";
import { type Chapter, Player } from "./Player";
import { RecordPicker } from "./RecordPicker";
import { CurrentSegment, SegmentList } from "./SegmentList";
import { UnderstoodButton } from "./UnderstoodButton";
import { lastPlace, type Seek } from "./useMediaPlaces";

/** Neighbouring segments with the same title are one chapter. */
export function groupByTitle(segments: readonly Segment[]) {
  const groups: { title: string; segments: Segment[] }[] = [];
  for (const segment of segments) {
    const title = segment.title ?? "";
    const last = groups.at(-1);
    if (last?.title === title) last.segments.push(segment);
    else groups.push({ title, segments: [segment] });
  }
  return groups;
}

/** Video or audio with its transcript, and links to the pages it shows. */
export function PlayerPane({
  record,
  records,
  seek,
  links,
  onSelect,
  onOpenPlace,
  onRefresh,
}: {
  record: MediaRecordData;
  /** All files to choose from. */
  records: readonly MediaRecordData[];
  /** A new object starts a jump to its position. */
  seek: Seek | null;
  links: ReadonlyMap<string, LinkedPlace[]>;
  onSelect: (record: MediaRecordData) => void;
  onOpenPlace: (record: MediaRecordData, place: number) => void;
  onRefresh: () => void;
}) {
  const player = useRef<MediaPlayerInstance>(null);
  const playerBox = useRef<HTMLDivElement>(null);
  const isReady = useRef(false);
  /** Where to go once the file can be played. */
  const target = useRef(lastPlace.read(record.id));

  const [time, setTime] = useState(0);
  const [measured, setMeasured] = useState(0);
  const duration = record.durationSeconds ?? measured;

  function jump() {
    if (!isReady.current || !player.current || target.current == null) return;
    player.current.currentTime = target.current;
    target.current = undefined;
  }

  useEffect(() => {
    if (!seek) return;
    target.current = seek.seconds;
    jump();
    // The transcript can be so long that the video is out of sight.
    playerBox.current?.scrollIntoView({ block: "nearest" });
  }, [seek]);

  const segments = useMemo(
    () =>
      record.segments.toSorted(
        (a, b) => (a.startTime ?? 0) - (b.startTime ?? 0),
      ),
    [record.segments],
  );
  const groups = useMemo(() => groupByTitle(segments), [segments]);
  const chapters = useMemo(
    (): Chapter[] =>
      // Without titles there is nothing to choose from in the player.
      duration > 0 && groups.some(({ title }) => title)
        ? groups.map(({ title, segments: [first] }, index) => ({
            text: title,
            startTime: first.startTime ?? 0,
            endTime: groups[index + 1]?.segments[0].startTime ?? duration,
          }))
        : [],
    [groups, duration],
  );
  const thumbnails = useMemo(
    () =>
      segments
        .filter(({ thumbnail }) => thumbnail)
        .map(({ startTime, thumbnail }) => ({
          startTime: startTime ?? 0,
          url: thumbnail,
        })),
    [segments],
  );

  const currentIndex = segments.findLastIndex(
    ({ startTime }) => (startTime ?? 0) <= time,
  );
  const current = segments.at(currentIndex === -1 ? 0 : currentIndex);
  const start = current?.startTime ?? 0;
  const end = segments[currentIndex + 1]?.startTime ?? duration;

  return (
    <div className="flex min-w-0 flex-col gap-3">
      <RecordPicker
        label={record.type === "AUDIO" ? "Audio" : "Video"}
        record={record}
        records={records}
        onSelect={onSelect}
      />
      <div ref={playerBox} className="min-w-0 scroll-my-3">
        {record.downloadUrl ? (
          <Player
            ref={player}
            file={record}
            captions={record.closedCaptions}
            chapters={chapters}
            thumbnails={thumbnails}
            onReady={() => {
              isReady.current = true;
              jump();
            }}
            onTime={(seconds) => {
              const next = Math.floor(seconds);
              if (next === time) return;
              setTime(next);
              if (next > 0) lastPlace.save(record.id, next);
            }}
            onDuration={setMeasured}
            onRetry={() => {
              isReady.current = false;
              target.current = time;
              onRefresh();
            }}
          />
        ) : (
          <MissingFile name={record.name} />
        )}
      </div>
      {record.downloadUrl && (
        <div className="flex flex-wrap gap-2">
          <UnderstoodButton _record={record} />
          <DownloadButton file={record} />
        </div>
      )}
      {current && (
        <CurrentSegment
          segment={current}
          progress={
            end > start ? Math.max(0, (time - start) / (end - start)) : 0
          }
          links={links.get(current.id)}
          onOpenPlace={onOpenPlace}
        />
      )}
      {segments.length > 1 && (
        <SegmentList
          groups={groups}
          currentId={current?.id}
          links={links}
          onJump={(seconds) => onOpenPlace(record, seconds)}
          onOpenPlace={onOpenPlace}
        />
      )}
    </div>
  );
}
