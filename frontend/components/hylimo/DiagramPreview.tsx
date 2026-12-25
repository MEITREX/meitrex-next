import { LoadingState } from "@/components/ui/LoadingState";
import { ZoomIn, ZoomOut } from "@mui/icons-material";
import { Alert, IconButton } from "@mui/material";
import { type ReactNode, useEffect, useState } from "react";

type Drawn = { source: string; url?: string; problem?: string };

const ZOOMS = [100, 175, 300, 500];

/** A diagram as a picture, for screens that are too small for the editor. */
export function DiagramPreview({
  title,
  source,
  hint,
}: {
  title: string;
  source: string;
  hint?: ReactNode;
}) {
  const [drawn, setDrawn] = useState<Drawn>();
  const [zoom, setZoom] = useState(0);

  useEffect(() => {
    let isCurrent = true;
    // loaded when needed, because it is large
    import("./renderDiagram")
      .then(({ renderDiagram }) => renderDiagram(source))
      .then((svg) => {
        const url = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`;
        if (isCurrent) setDrawn({ source, url });
      })
      .catch((error: Error) => {
        if (isCurrent) setDrawn({ source, problem: error.message });
      });
    return () => {
      isCurrent = false;
    };
  }, [source]);

  const isDrawing = drawn?.source !== source;

  return (
    <div>
      <div className="mb-2 flex items-center">
        <h3 className="grow text-base font-medium">{title}</h3>
        <IconButton
          aria-label="Smaller"
          disabled={zoom === 0}
          onClick={() => setZoom(zoom - 1)}
        >
          <ZoomOut />
        </IconButton>
        <IconButton
          aria-label="Larger"
          disabled={zoom === ZOOMS.length - 1}
          onClick={() => setZoom(zoom + 1)}
        >
          <ZoomIn />
        </IconButton>
      </div>
      {hint && <p className="mb-2 text-sm text-fg-muted">{hint}</p>}
      {isDrawing ? (
        <LoadingState label="Drawing diagram" />
      ) : drawn.problem ? (
        <Alert severity="warning">
          <p>The diagram can&apos;t be drawn.</p>
          <p className="whitespace-pre-line wrap-anywhere">{drawn.problem}</p>
        </Alert>
      ) : (
        // white in dark mode, too: the colours of the diagram are made for it
        <div className="max-h-[60vh] overflow-auto rounded-box border border-line-strong bg-white p-2">
          <img
            src={drawn.url}
            alt={`${title}. Its code is below.`}
            className="max-w-none"
            style={{ width: `${ZOOMS[zoom]}%` }}
          />
        </div>
      )}
      <details className="mt-2">
        <summary className="flex min-h-tap cursor-pointer items-center text-primary">
          Show the code
        </summary>
        <pre className="max-h-80 overflow-auto rounded-box bg-surface-muted p-3 text-[13px]">
          {source}
        </pre>
      </details>
    </div>
  );
}
