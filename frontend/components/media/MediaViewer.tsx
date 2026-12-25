import type { MediaViewerFragment$key } from "@/__generated__/MediaViewerFragment.graphql";
import { Tab, Tabs } from "@mui/material";
import { useMemo, useRef } from "react";
import { graphql, useFragment } from "react-relay";
import { useResizeObserver } from "usehooks-ts";
import { DocumentPane } from "./DocumentPane";
import { linkedPlaces } from "./mediaContent";
import { PlayerPane } from "./PlayerPane";
import { SplitPanes } from "./SplitPanes";
import { useMediaPlaces } from "./useMediaPlaces";

/** From this width on, video and document fit side by side. */
const SPLIT_WIDTH = 800;

/**
 * All files of a media content: videos on one side, documents on the other,
 * and links between the places where both show the same.
 */
export function MediaViewer({
  _content,
  onRefresh,
}: {
  _content: MediaViewerFragment$key;
  /** Loads the content again, with new addresses for the files. */
  onRefresh: () => void;
}) {
  const content = useFragment(
    graphql`
      fragment MediaViewerFragment on MediaContent {
        id
        segmentLinks {
          segment1 {
            id
          }
          segment2 {
            id
          }
        }
        mediaRecords {
          id
          type
          name
          contentType
          fileSize
          durationSeconds
          downloadUrl
          attachmentUrl
          standardizedDownloadUrl
          closedCaptions
          ...UnderstoodButtonFragment
          segments {
            id
            thumbnail
            title
            ... on DocumentRecordSegment {
              page
            }
            ... on VideoRecordSegment {
              startTime
              transcript
            }
          }
        }
      }
    `,
    _content,
  );
  const places = useMediaPlaces(content.mediaRecords);
  const { player, document } = places;
  const links = useMemo(() => linkedPlaces(content), [content]);

  const box = useRef<HTMLDivElement>(null!);
  const { width = 0 } = useResizeObserver({ ref: box, box: "border-box" });
  const hasBoth = !!player && !!document;
  const isSplit = width >= SPLIT_WIDTH;

  const playerPane = player && (
    <PlayerPane
      key={player.id}
      record={player}
      records={places.players}
      seek={places.seek?.recordId === player.id ? places.seek : null}
      links={links}
      onSelect={places.select}
      onOpenPlace={places.openPlace}
      onRefresh={onRefresh}
    />
  );
  const documentPane = document && (
    <DocumentPane
      key={document.id}
      record={document}
      records={places.documents}
      version={places.version}
      onVersionChange={(version) => places.setVersion(document, version)}
      page={places.page}
      onPageChange={(page) =>
        places.version && places.setPage(document, places.version, page)
      }
      hasSegmentPages={places.hasSegmentPages}
      links={links}
      onSelect={places.select}
      onOpenPlace={places.openPlace}
      onRefresh={onRefresh}
    />
  );

  return (
    <div ref={box} className="min-w-0">
      {hasBoth && !isSplit && (
        <Tabs
          value={places.side}
          onChange={(_, side) => places.setSide(side)}
          variant="fullWidth"
          aria-label="Kind of file"
          sx={{ mb: 2 }}
        >
          <Tab
            value="player"
            label={player.type === "AUDIO" ? "Audio" : "Video"}
          />
          <Tab value="document" label="Document" />
        </Tabs>
      )}
      {hasBoth ? (
        <SplitPanes
          label="the video"
          left={playerPane}
          right={documentPane}
          shown={isSplit ? "both" : places.side === "player" ? "left" : "right"}
        />
      ) : (
        (playerPane ?? documentPane)
      )}
    </div>
  );
}
