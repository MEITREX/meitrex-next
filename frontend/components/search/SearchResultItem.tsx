import type { SearchResultItemFragmentMedia$key } from "@/__generated__/SearchResultItemFragmentMedia.graphql";
import { Button, styled } from "@mui/material";
import Tooltip, {
  tooltipClasses,
  type TooltipProps,
} from "@mui/material/Tooltip";
import dayjs from "dayjs";
import duration from "dayjs/plugin/duration";
import { Link } from "@/src/navigation";
import { useLayoutEffect, useRef, useState } from "react";
import { graphql, useFragment } from "react-relay";

dayjs.extend(duration);

export const NoMaxWidthTooltip = styled(
  ({ className, ...props }: TooltipProps) => (
    <Tooltip {...props} classes={{ popper: className }} />
  ),
)({
  [`& .${tooltipClasses.tooltip}`]: {
    maxWidth: "none",
  },
});

/** One place in a document or video: picture, link to it, and its text. */
export function SearchResultMediaItem({
  _searchResult,
  href,
}: {
  _searchResult: SearchResultItemFragmentMedia$key;
  /** Address of the media record; the position is added here. */
  href: string;
}) {
  const { mediaRecordSegment: segment } = useFragment(
    graphql`
      fragment SearchResultItemFragmentMedia on MediaRecordSegmentSemanticSearchResult {
        mediaRecordSegment {
          __typename
          ... on VideoRecordSegment {
            thumbnail
            transcript
            startTime
          }
          ... on DocumentRecordSegment {
            thumbnail
            text
            page
          }
        }
      }
    `,
    _searchResult,
  );

  if (segment.__typename === "%other") return null;

  const isVideo = segment.__typename === "VideoRecordSegment";
  const position = isVideo
    ? dayjs.duration(segment.startTime, "seconds").format("HH:mm:ss")
    : `Page ${segment.page + 1}`;
  const target = isVideo
    ? `${href}&videoPosition=${segment.startTime}`
    : `${href}&page=${segment.page + 1}`;

  return (
    <li className="flex gap-3 py-3 sm:gap-4">
      <NoMaxWidthTooltip
        placement="right"
        title={
          <img
            alt=""
            src={segment.thumbnail}
            className="h-[50vh] max-w-[50vw] object-contain"
          />
        }
      >
        <Link href={target} tabIndex={-1} aria-hidden className="flex-none">
          <img
            alt=""
            loading="lazy"
            src={segment.thumbnail}
            className="w-24 rounded-control border border-line object-contain sm:w-44"
          />
        </Link>
      </NoMaxWidthTooltip>
      <div className="min-w-0 grow">
        <Link
          href={target}
          className="flex min-h-8 w-fit items-center rounded-control font-medium text-primary hover:underline max-wide:min-h-tap"
        >
          {position}
        </Link>
        <ClampedText text={isVideo ? segment.transcript : segment.text} />
      </div>
    </li>
  );
}

/** The first lines of a text, and a button for the rest if there is more. */
function ClampedText({ text }: { text: string }) {
  const [isExpanded, setExpanded] = useState(false);
  const [isLong, setLong] = useState(false);
  const ref = useRef<HTMLParagraphElement>(null);

  useLayoutEffect(() => {
    const element = ref.current;
    if (element && !isExpanded) {
      setLong(element.scrollHeight > element.clientHeight + 1);
    }
  }, [text, isExpanded]);

  return (
    <>
      <p
        ref={ref}
        className={`text-sm whitespace-pre-line text-fg-muted wrap-anywhere ${
          isExpanded ? "" : "line-clamp-4"
        }`}
      >
        {text.replace(/\n{2,}/g, "\n")}
      </p>
      {(isLong || isExpanded) && (
        <Button
          size="small"
          aria-expanded={isExpanded}
          onClick={() => setExpanded(!isExpanded)}
          sx={{ ml: -1.5 }}
        >
          {isExpanded ? "Show less" : "Show more"}
        </Button>
      )}
    </>
  );
}
