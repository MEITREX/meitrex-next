import { dispatch } from "@/src/bus";
import { Search } from "@mui/icons-material";
import { Button } from "@mui/material";

/** Opens the drawer of `SimilarSegments`, which has to be on the page. */
export function SimilarButton({ segmentId }: { segmentId: string }) {
  return (
    <Button
      size="small"
      startIcon={<Search />}
      onClick={() => dispatch({ type: "searchSimilarEntity", segmentId })}
    >
      Similar content
    </Button>
  );
}
