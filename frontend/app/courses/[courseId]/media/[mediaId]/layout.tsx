import { SplitPanes } from "@/components/media/SplitPanes";
import { useIsWide } from "@/src/useIsWide";
import { ChevronLeft } from "@mui/icons-material";
import { Button } from "@mui/material";
import { Link, useParams, usePathname } from "@/src/navigation";
import type { ReactNode } from "react";
import MediaPage from "./MediaPage";

/** The files, and next to them the forum; on phones only one of them. */
export default function MediaForumLayout({
  children,
}: {
  children: ReactNode;
}) {
  const { courseId, mediaId } = useParams<{
    courseId: string;
    mediaId: string;
  }>();
  const isForumOpen = usePathname().includes("/forum");
  const isWide = useIsWide();

  if (isForumOpen && !isWide) {
    return (
      <main>
        <Button
          component={Link}
          href={`/courses/${courseId}/media/${mediaId}`}
          startIcon={<ChevronLeft />}
          sx={{ mb: 1, ml: -1 }}
        >
          Back to the files
        </Button>
        {children}
      </main>
    );
  }

  return (
    <main>
      <SplitPanes
        label="the files"
        left={<MediaPage />}
        right={
          isForumOpen && (
            // Both can be read at the same time, each with its own scroll bar.
            <section
              aria-label="Forum"
              className="sticky top-0 max-h-dvh overflow-y-auto pb-6"
            >
              {children}
            </section>
          )
        }
      />
    </main>
  );
}
