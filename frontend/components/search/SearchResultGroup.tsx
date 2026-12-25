import type { SearchResultGroupAssessmentFragment$key } from "@/__generated__/SearchResultGroupAssessmentFragment.graphql";
import type { SearchResultGroupMediaFragment$key } from "@/__generated__/SearchResultGroupMediaFragment.graphql";
import type { SearchResultGroupMediaRecordFragment$key } from "@/__generated__/SearchResultGroupMediaRecordFragment.graphql";
import { contentKind } from "@/components/content-link/contentKind";
import { Card } from "@/components/ui/Card";
import { TypeChip } from "@/components/ui/TypeChip";
import { ExpandMore } from "@mui/icons-material";
import { Button, IconButton } from "@mui/material";
import { Link } from "@/src/navigation";
import { type ReactNode, useId, useState } from "react";
import { graphql, useFragment } from "react-relay";
import { SearchResultMediaItem } from "./SearchResultItem";

/** All places found in one document or video. */
export function MediaRecordSearchResultGroup({
  _searchResults,
  collapsedResultCount,
}: {
  _searchResults: SearchResultGroupMediaFragment$key;
  /** How many places are shown before "Show less relevant results". */
  collapsedResultCount: number;
}) {
  const searchResults = useFragment(
    graphql`
      fragment SearchResultGroupMediaFragment on MediaRecordSegmentSemanticSearchResult
      @relay(plural: true) {
        ...SearchResultItemFragmentMedia
        mediaRecordSegment {
          __typename
          id
          # The interface itself has no mediaRecord.
          ... on VideoRecordSegment {
            mediaRecord {
              ...SearchResultGroupMediaRecordFragment
            }
          }
          ... on DocumentRecordSegment {
            mediaRecord {
              ...SearchResultGroupMediaRecordFragment
            }
          }
        }
      }
    `,
    _searchResults,
  );
  const segment = searchResults[0].mediaRecordSegment;
  const mediaRecord = useFragment<SearchResultGroupMediaRecordFragment$key>(
    graphql`
      fragment SearchResultGroupMediaRecordFragment on MediaRecord {
        id
        name
        type
        contents {
          id
          metadata {
            name
            course {
              id
              title
            }
            chapter {
              id
              title
            }
          }
        }
      }
    `,
    segment.__typename === "%other" ? null : segment.mediaRecord,
  );
  const listId = useId();
  const [isExpanded, setExpanded] = useState(true);
  const [showAll, setShowAll] = useState(false);

  const content = mediaRecord?.contents.find((candidate) => candidate != null);
  if (!mediaRecord || !content) return null;

  const { course, chapter, name } = content.metadata;
  const parameter =
    segment.__typename === "VideoRecordSegment"
      ? "selectedVideo"
      : "selectedDocument";
  const href = `/courses/${course.id}/media/${content.id}?${parameter}=${mediaRecord.id}`;
  const shown = showAll
    ? searchResults
    : searchResults.slice(0, collapsedResultCount);

  return (
    <Card as="li">
      <div className="flex items-start gap-2">
        <div className="min-w-0 grow">
          <Trail
            links={[
              { title: course.title, href: `/courses/${course.id}` },
              {
                title: chapter.title,
                href: `/courses/${course.id}?chapterId=${chapter.id}`,
              },
              {
                title: name,
                href: `/courses/${course.id}/media/${content.id}`,
              },
            ]}
          />
          <ResultTitle
            href={href}
            chip={
              <TypeChip type="media">
                {mediaTypes[mediaRecord.type] ?? "File"}
              </TypeChip>
            }
          >
            {mediaRecord.name}
          </ResultTitle>
        </div>
        <IconButton
          aria-label={isExpanded ? "Hide results" : "Show results"}
          aria-expanded={isExpanded}
          aria-controls={listId}
          onClick={() => setExpanded(!isExpanded)}
        >
          <ExpandMore sx={{ rotate: isExpanded ? "180deg" : undefined }} />
        </IconButton>
      </div>

      <div id={listId} hidden={!isExpanded}>
        <ul className="mt-2 divide-y divide-line border-t border-line">
          {shown.map((result) => (
            <SearchResultMediaItem
              key={result.mediaRecordSegment.id}
              href={href}
              _searchResult={result}
            />
          ))}
        </ul>
        {searchResults.length > collapsedResultCount && (
          <Button onClick={() => setShowAll(!showAll)}>
            {showAll
              ? "Hide less relevant results"
              : "Show less relevant results"}
          </Button>
        )}
      </div>
    </Card>
  );
}

const mediaTypes: Record<string, string> = {
  AUDIO: "Audio",
  DOCUMENT: "Document",
  IMAGE: "Image",
  PRESENTATION: "Slides",
  VIDEO: "Video",
};

export function AssessmentSearchResultGroup({
  _searchResults,
}: {
  _searchResults: SearchResultGroupAssessmentFragment$key;
}) {
  const { assessment } = useFragment(
    graphql`
      fragment SearchResultGroupAssessmentFragment on AssessmentSemanticSearchResult {
        assessment {
          __typename
          id
          ... on AssignmentAssessment {
            assignment {
              assignmentType
            }
          }
          metadata {
            name
            chapter {
              id
              title
            }
            course {
              id
              title
            }
          }
        }
      }
    `,
    _searchResults,
  );

  const { type, label, path } = contentKind(assessment.__typename, {
    assignmentType: assessment.assignment?.assignmentType,
  });
  const { name, chapter, course } = assessment.metadata;

  return (
    <Card as="li">
      <Trail
        links={[
          { title: course.title, href: `/courses/${course.id}` },
          {
            title: chapter.title,
            href: `/courses/${course.id}?chapterId=${chapter.id}`,
          },
        ]}
      />
      <ResultTitle
        href={`/courses/${course.id}/${path}/${assessment.id}`}
        chip={<TypeChip type={type}>{label}</TypeChip>}
      >
        {name}
      </ResultTitle>
    </Card>
  );
}

function ResultTitle({
  href,
  chip,
  children,
}: {
  href: string;
  chip: ReactNode;
  children: ReactNode;
}) {
  return (
    <h3 className="flex flex-wrap items-center gap-x-2 text-base font-medium">
      <Link
        href={href}
        className="flex min-h-8 min-w-0 items-center rounded-control wrap-anywhere hover:underline max-wide:min-h-tap"
      >
        {children}
      </Link>
      {chip}
    </h3>
  );
}

/** Where a result belongs: course, chapter, content. */
function Trail({ links }: { links: { title: string; href: string }[] }) {
  return (
    <nav
      aria-label="Place in the course"
      className="text-[13px]/5 text-fg-muted max-wide:mb-1 max-wide:leading-7"
    >
      {links.map(({ title, href }, index) => (
        <span key={href}>
          {index > 0 && <span aria-hidden> › </span>}
          <Link href={href} className="wrap-anywhere hover:underline">
            {title}
          </Link>
        </span>
      ))}
    </nav>
  );
}
