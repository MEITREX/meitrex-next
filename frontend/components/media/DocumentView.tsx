import { OfficeViewer } from "@/components/office/OfficeViewer";
import {
  officeKind,
  pdfPageOfSlide,
  slideOfPdfPage,
} from "@/components/office/officeKind";
import { LoadingState } from "@/components/ui/LoadingState";
import { ToggleButton, ToggleButtonGroup } from "@mui/material";
import { lazy, Suspense, useState } from "react";
import { type FileInfo, pdfUrl } from "./fileKind";
import { useStableUrl } from "./useStableUrl";

// large, so it is loaded when needed
const PdfViewer = lazy(() =>
  import("@/components/PdfViewer").then((module) => ({
    default: module.PdfViewer,
  })),
);

export type DocumentVersion = "original" | "pdf";

/** The versions of a document that can be shown, the preferred one first. */
export function versionsOf(file: FileInfo): DocumentVersion[] {
  const versions: DocumentVersion[] = [];
  if (officeKind(file.name, file.contentType)) versions.push("original");
  if (pdfUrl(file)) versions.push("pdf");
  return versions;
}

/** A PDF, or an Office file with a switch to its PDF version. */
export function DocumentView({
  file,
  version,
  onVersionChange,
  page,
  onPageChange,
  onProgressChange,
  onRetry,
  thumbnails,
}: {
  file: FileInfo;
  version: DocumentVersion;
  onVersionChange: (version: DocumentVersion) => void;
  /**
   * 1-based page or sheet of this version. For slides it is always the page of
   * the PDF, which has no hidden slides.
   */
  page: number | undefined;
  onPageChange: (page: number) => void;
  onProgressChange?: (fraction: number) => void;
  /** Called to get new addresses after an error. */
  onRetry?: () => void;
  /** Pictures of the pages of the PDF. */
  thumbnails?: ReadonlyMap<number, string>;
}) {
  const kind = officeKind(file.name, file.contentType);
  const pdf = pdfUrl(file);
  const isOriginal = kind !== null && (version === "original" || !pdf);
  const [url, renewUrl] = useStableUrl(
    isOriginal ? file.downloadUrl : (pdf ?? ""),
  );

  const [hiddenSlides, setHiddenSlides] = useState<readonly number[]>([]);
  const isSlides = kind === "pptx";

  function handleOriginalPage(next: number) {
    const known = isSlides ? pdfPageOfSlide(next, hiddenSlides) : next;
    if (known !== null) onPageChange(known);
  }

  return (
    <div className="flex min-w-0 flex-col gap-2">
      {kind && pdf && (
        <ToggleButtonGroup
          exclusive
          size="small"
          aria-label="Version of the document"
          value={isOriginal ? "original" : "pdf"}
          onChange={(_, next: DocumentVersion | null) =>
            next && onVersionChange(next)
          }
        >
          <ToggleButton value="original" sx={{ textTransform: "none", px: 2 }}>
            Original
          </ToggleButton>
          <ToggleButton value="pdf" sx={{ textTransform: "none", px: 2 }}>
            PDF
          </ToggleButton>
        </ToggleButtonGroup>
      )}
      {isOriginal ? (
        <OfficeViewer
          key={url}
          url={url}
          name={file.name}
          kind={kind}
          page={
            page !== undefined && isSlides
              ? slideOfPdfPage(page, hiddenSlides)
              : page
          }
          onPageChange={handleOriginalPage}
          onLoad={(info) => setHiddenSlides(info.hiddenSlides)}
          className="h-[70dvh] min-h-80 w-full"
        />
      ) : (
        <Suspense fallback={<LoadingState label="Loading document" />}>
          <PdfViewer
            key={url}
            url={url}
            page={page}
            onPageChange={onPageChange}
            onProgressChange={onProgressChange}
            onRetry={() => {
              renewUrl();
              onRetry?.();
            }}
            thumbnails={thumbnails}
          />
        </Suspense>
      )}
    </div>
  );
}
