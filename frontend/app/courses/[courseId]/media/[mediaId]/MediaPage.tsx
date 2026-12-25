import type { MediaPageQuery } from "@/__generated__/MediaPageQuery.graphql";
import { ContentTags } from "@/components/ContentTags";
import { MediaViewer } from "@/components/media/MediaViewer";
import { StaffActions } from "@/components/media/StaffActions";
import { StaffFiles } from "@/components/media/StaffFiles";
import { usePublicSettings } from "@/src/publicSettings";
import { PageError } from "@/components/PageError";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { PageView, usePageView } from "@/src/currentView";
import { isUUID } from "@/src/utils";
import { ForumOutlined, LockOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import { Link, useParams, usePathname } from "@/src/navigation";
import { useCallback, useState, useTransition } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { SimilarSegments } from "./SimilarSegments";

export default function MediaPage() {
  const { mediaId, courseId } = useParams<{
    mediaId: string;
    courseId: string;
  }>();

  if (!isUUID(courseId) || !isUUID(mediaId)) {
    return <PageError message="This address is not complete." />;
  }
  return <Media key={mediaId} mediaId={mediaId} courseId={courseId} />;
}

function Media({ mediaId, courseId }: { mediaId: string; courseId: string }) {
  const [pageView] = usePageView();
  const isStaff = pageView === PageView.Lecturer;

  const [fetchKey, setFetchKey] = useState(0);
  const [, startTransition] = useTransition();
  const refresh = useCallback(
    () => startTransition(() => setFetchKey((key) => key + 1)),
    [],
  );
  const {
    findContentsByIds: [content],
  } = useLazyLoadQuery<MediaPageQuery>(
    graphql`
      query MediaPageQuery($mediaId: UUID!) {
        findContentsByIds(ids: [$mediaId]) {
          __typename
          id
          isAvailableToBeWorkedOn
          metadata {
            name
            ...ContentTags
          }
          ... on MediaContent {
            mediaRecords {
              id
              downloadUrl
            }
          }
          ...MediaViewerFragment @alias(as: "media")
        }
      }
    `,
    { mediaId },
    // The addresses of the files are valid for a few hours only.
    { fetchPolicy: "network-only", fetchKey },
  );

  if (!content) {
    return (
      <PageError
        title="Content not found"
        message="It may have been deleted, or you have no access to it."
      />
    );
  }

  const { metadata, media, mediaRecords } = content;
  if (!media || !mediaRecords) {
    return (
      <PageError
        title={metadata.name}
        message="This content is not a document or video."
      />
    );
  }

  const isLocked =
    !content.isAvailableToBeWorkedOn &&
    mediaRecords.every(({ downloadUrl }) => !downloadUrl);

  return (
    <div className="flex flex-col gap-4">
      <SimilarSegments />
      <div>
        <PageHeader
          title={metadata.name}
          back={{ href: `/courses/${courseId}`, label: "Course" }}
          actions={
            <>
              <ForumLink courseId={courseId} mediaId={mediaId} />
              {isStaff && (
                <StaffActions
                  contentId={mediaId}
                  courseId={courseId}
                  onSaved={refresh}
                />
              )}
            </>
          }
        />
        <ContentTags metadata={metadata} />
      </div>
      {mediaRecords.length === 0 ? (
        <EmptyState title="No files yet">
          {isStaff
            ? "Choose Edit to add documents and videos."
            : "Your lecturer has not added a file yet."}
        </EmptyState>
      ) : isLocked ? (
        <EmptyState title="Still locked" icon={<LockOutlined />}>
          Finish the earlier contents of the course to open this one.
        </EmptyState>
      ) : (
        <MediaViewer _content={media} onRefresh={refresh} />
      )}
      {isStaff && mediaRecords.length > 0 && (
        <StaffFiles
          contentId={mediaId}
          courseId={courseId}
          onChanged={refresh}
        />
      )}
    </div>
  );
}

/** Opens and closes the forum of this content next to it. */
function ForumLink({
  courseId,
  mediaId,
}: {
  courseId: string;
  mediaId: string;
}) {
  const isOpen = usePathname().includes("/forum");
  if (!usePublicSettings(courseId).isOn("media.forum.enabled")) return null;

  const base = `/courses/${courseId}/media/${mediaId}`;
  return (
    <Button
      component={Link}
      href={isOpen ? base : `${base}/forum`}
      variant="outlined"
      startIcon={<ForumOutlined />}
    >
      {isOpen ? "Close forum" : "Forum"}
    </Button>
  );
}
