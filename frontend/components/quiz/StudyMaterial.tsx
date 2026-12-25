import { SimilarSegments } from "@/app/courses/[courseId]/media/[mediaId]/SimilarSegments";
import { dispatch } from "@/src/bus";
import { Search } from "@mui/icons-material";
import { Alert, Button } from "@mui/material";
import { ErrorBoundary } from "react-error-boundary";

/** Searches the material of the course for a question or a flashcard. */
export function StudyMaterialButton({ segmentId }: { segmentId: string }) {
  return (
    <Button
      startIcon={<Search />}
      onClick={() => dispatch({ type: "searchSimilarEntity", segmentId })}
      sx={{ alignSelf: "start", ml: -1.5 }}
    >
      Study material
    </Button>
  );
}

/** Shows what the buttons find. Needed once on a page with such buttons. */
export function StudyMaterialDrawer() {
  return (
    <ErrorBoundary
      fallback={
        <Alert severity="info" sx={{ my: 2 }}>
          Study material can&apos;t be searched at the moment.
        </Alert>
      }
    >
      <SimilarSegments />
    </ErrorBoundary>
  );
}
