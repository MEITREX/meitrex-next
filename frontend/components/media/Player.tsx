import { ErrorState } from "@/components/ui/ErrorState";
import {
  MediaPlayer,
  type MediaPlayerInstance,
  MediaProvider,
  type PlayerSrc,
  Track,
} from "@vidstack/react";
import {
  DefaultAudioLayout,
  defaultLayoutIcons,
  DefaultVideoLayout,
} from "@vidstack/react/player/layouts/default";
// The layouts only overwrite the theme if they come after it.
import "@vidstack/react/player/styles/default/theme.css";
import "@vidstack/react/player/styles/default/layouts/audio.css";
import "@vidstack/react/player/styles/default/layouts/video.css";
import { type Ref, useMemo, useState } from "react";
import type { FileInfo } from "./fileKind";
import { useStableUrl } from "./useStableUrl";

export type Chapter = { startTime: number; endTime: number; text: string };
export type Thumbnail = { startTime: number; url: string };

const KNOWN_TYPES = new Set([
  "video/mp4",
  "video/webm",
  "video/ogg",
  "video/3gp",
  "video/mpeg",
  "audio/mpeg",
  "audio/ogg",
  "audio/3gp",
  "audio/mp3",
  "audio/webm",
  "audio/flac",
]);

/**
 * The player decodes `&lt;` in captions and puts the result into the page as
 * HTML, so a tag in a text would become a real one.
 */
const withoutMarkup = (captions: string) =>
  captions.replaceAll("&lt;", "‹").replaceAll("&gt;", "›");

/** Video or audio with captions, chapters and pictures on the time line. */
export function Player({
  ref,
  file,
  captions,
  chapters,
  thumbnails,
  onTime,
  onDuration,
  onReady,
  onRetry,
}: {
  ref?: Ref<MediaPlayerInstance>;
  file: FileInfo;
  /** As WebVTT. */
  captions?: string | null;
  chapters?: Chapter[];
  thumbnails?: Thumbnail[];
  onTime?: (seconds: number) => void;
  onDuration?: (seconds: number) => void;
  /** The file can be played, and a position can be set. */
  onReady?: () => void;
  /** Called to get a new address after an error. */
  onRetry?: () => void;
}) {
  const [url, renewUrl] = useStableUrl(file.downloadUrl);
  const [hasFailed, setFailed] = useState(false);
  const isAudio = file.type === "AUDIO";

  const src = useMemo(() => {
    const type = file.contentType?.split(";", 1)[0] ?? "";
    return {
      src: url,
      // The player ignores files of types it does not know. With this type the
      // browser finds out by itself whether it can play them.
      type: KNOWN_TYPES.has(type) ? type : isAudio ? "audio/mpeg" : "video/mp4",
    } as PlayerSrc;
  }, [url, file.contentType, isAudio]);

  if (hasFailed) {
    return (
      <ErrorState
        title="The file can't be played"
        message="Your browser may not support its format. You can still download it."
        onRetry={() => {
          renewUrl();
          setFailed(false);
          onRetry?.();
        }}
      />
    );
  }

  return (
    <MediaPlayer
      ref={ref}
      src={src}
      title={file.name}
      viewType={isAudio ? "audio" : "video"}
      streamType="on-demand"
      playsInline
      className="max-wide:[--audio-button-size:44px] max-wide:[--audio-play-button-size:44px] max-wide:[--video-sm-button-size:44px]"
      onCanPlay={onReady}
      onError={() => setFailed(true)}
      onTimeUpdate={({ currentTime }) => onTime?.(currentTime)}
      onDurationChange={onDuration}
    >
      <MediaProvider />
      {captions && (
        <Track
          content={withoutMarkup(captions)}
          label="Captions"
          kind="captions"
          type="vtt"
          default={isAudio}
        />
      )}
      {!!chapters?.length && (
        <Track
          key={`${chapters.length} ${chapters.at(-1)?.endTime}`}
          content={{ cues: chapters }}
          label="Chapters"
          kind="chapters"
          type="json"
          default
        />
      )}
      {isAudio ? (
        <DefaultAudioLayout icons={defaultLayoutIcons} />
      ) : (
        <DefaultVideoLayout
          icons={defaultLayoutIcons}
          thumbnails={thumbnails?.length ? thumbnails : undefined}
        />
      )}
    </MediaPlayer>
  );
}
