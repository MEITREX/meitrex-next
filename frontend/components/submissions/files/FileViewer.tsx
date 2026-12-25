import { officeKind } from "@/components/office/officeKind";
import { EmptyState } from "@/components/ui/EmptyState";
import { LoadingState } from "@/components/ui/LoadingState";
import { Download, InsertDriveFileOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import { lazy, Suspense } from "react";

// Both are large, so they are loaded when needed.
const PdfViewer = lazy(() =>
  import("@/components/PdfViewer").then((module) => ({
    default: module.PdfViewer,
  })),
);
const OfficeViewer = lazy(() =>
  import("@/components/office/OfficeViewer").then((module) => ({
    default: module.OfficeViewer,
  })),
);

export type StoredFile = {
  readonly id: string;
  readonly name: string;
  readonly downloadUrl?: string | null;
};

const isPdf = (name: string) => /\.pdf$/i.test(name.trim());

/** Whether the file can be read here; everything else is a download. */
export function isViewable({ name, downloadUrl }: StoredFile) {
  return !!downloadUrl && (isPdf(name) || officeKind(name) !== null);
}

/** Shows a PDF or Office file without downloading it. Fills its parent. */
export function FileViewer({ file }: { file: StoredFile }) {
  return (
    <Suspense fallback={<LoadingState label="Loading file" />}>
      <Viewer file={file} />
    </Suspense>
  );
}

function Viewer({ file }: { file: StoredFile }) {
  const { name, downloadUrl } = file;
  const kind = officeKind(name);

  if (downloadUrl && kind) {
    return (
      <OfficeViewer
        key={file.id}
        url={downloadUrl}
        name={name}
        kind={kind}
        className="h-full w-full"
      />
    );
  }
  if (downloadUrl && isPdf(name)) {
    return (
      <div className="thin-scrollbar h-full overflow-y-auto">
        <PdfViewer key={file.id} url={downloadUrl} />
      </div>
    );
  }
  return (
    <EmptyState
      title="This file can't be shown here"
      icon={<InsertDriveFileOutlined />}
      action={
        downloadUrl && (
          <Button
            variant="contained"
            startIcon={<Download />}
            href={downloadUrl}
            target="_blank"
            rel="noreferrer"
          >
            Download
          </Button>
        )
      }
    >
      {downloadUrl
        ? "Download it to open it with a program on your device."
        : "It has not arrived completely."}
    </EmptyState>
  );
}
