import type { SimilarSegmentsQuery } from "@/__generated__/SimilarSegmentsQuery.graphql";
import SearchResultsBox from "@/components/search/SearchResultsBox";
import { EmptyState } from "@/components/ui/EmptyState";
import { ErrorState } from "@/components/ui/ErrorState";
import { LoadingState } from "@/components/ui/LoadingState";
import useBus from "@/src/bus";
import { hasErrorCode } from "@/src/request";
import { Close } from "@mui/icons-material";
import { Drawer, FormControlLabel, IconButton, Switch } from "@mui/material";
import { useParams, usePathname, useSearchParams } from "@/src/navigation";
import { Suspense, useState } from "react";
import { ErrorBoundary } from "react-error-boundary";
import { graphql, useLazyLoadQuery } from "react-relay";

/**
 * A drawer with content similar to a segment, a question or a flashcard. It
 * opens on the bus event `searchSimilarEntity`.
 */
export function SimilarSegments() {
  const { courseId } = useParams<{ courseId?: string }>();
  const [segmentId, setSegmentId] = useState<string | null>(null);
  const [isOpen, setOpen] = useState(false);
  const [onlyThisCourse, setOnlyThisCourse] = useState(true);

  useBus("searchSimilarEntity", (event) => {
    setSegmentId(event.segmentId);
    setOpen(true);
  });

  // A result has been opened.
  const address = `${usePathname()}?${useSearchParams()}`;
  const [lastAddress, setLastAddress] = useState(address);
  if (address !== lastAddress) {
    setLastAddress(address);
    setOpen(false);
  }

  const courses = courseId && onlyThisCourse ? [courseId] : undefined;

  return (
    <Drawer
      open={isOpen}
      onClose={() => setOpen(false)}
      anchor="right"
      aria-labelledby="similar-content"
      slotProps={{
        paper: { sx: { width: { xs: "100%", md: "min(66vw, 860px)" } } },
      }}
    >
      <div className="flex min-h-16 flex-none items-center gap-2 border-b border-line pt-[env(safe-area-inset-top)] pr-2 pl-4">
        <h2 id="similar-content" className="grow text-[19px]/6 font-medium">
          Similar content
        </h2>
        <IconButton aria-label="Close" onClick={() => setOpen(false)}>
          <Close />
        </IconButton>
      </div>
      <div className="min-h-0 grow overflow-y-auto p-4">
        {courseId && (
          <FormControlLabel
            sx={{ mb: 1.5 }}
            control={
              <Switch
                checked={onlyThisCourse}
                onChange={(_, isOn) => setOnlyThisCourse(isOn)}
              />
            }
            label="Search only this course"
          />
        )}
        {segmentId && (
          <ErrorBoundary
            resetKeys={[segmentId, onlyThisCourse]}
            fallbackRender={({ error, resetErrorBoundary }) =>
              // A question or flashcard that is not in the index (yet).
              hasErrorCode(error, "NOT_FOUND") ? (
                <NothingFound />
              ) : (
                <ErrorState
                  message="Similar content can't be searched at the moment."
                  onRetry={resetErrorBoundary}
                />
              )
            }
          >
            <Suspense fallback={<LoadingState label="Searching" />}>
              <Results segmentId={segmentId} courses={courses} />
            </Suspense>
          </ErrorBoundary>
        )}
      </div>
    </Drawer>
  );
}

function Results({
  segmentId,
  courses,
}: {
  segmentId: string;
  /** Nothing searches in all courses. */
  courses: string[] | undefined;
}) {
  const { getSemanticallySimilarEntities: results } =
    useLazyLoadQuery<SimilarSegmentsQuery>(
      graphql`
        query SimilarSegmentsQuery($segmentId: UUID!, $courses: [UUID!]) {
          getSemanticallySimilarEntities(
            segmentId: $segmentId
            count: 10
            courseWhitelist: $courses
          ) {
            ...SearchResultsBox
          }
        }
      `,
      { segmentId, courses },
    );

  return results.length > 0 ? (
    <SearchResultsBox searchResults={results} />
  ) : (
    <NothingFound />
  );
}

function NothingFound() {
  return <EmptyState title="Nothing similar found" />;
}
