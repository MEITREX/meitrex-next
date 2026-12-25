import { EmptyState } from "@/components/ui/EmptyState";
import { InsertDriveFileOutlined } from "@mui/icons-material";
import { useState } from "react";
import { DownloadButton } from "./DownloadButton";
import type { FileInfo } from "./fileKind";
import { useStableUrl } from "./useStableUrl";

/** For files that browsers can't show. */
export function UnviewableFile({ file }: { file: FileInfo }) {
  return (
    <EmptyState
      title="This file can't be shown here"
      icon={<InsertDriveFileOutlined />}
      action={<DownloadButton file={file} variant="contained" />}
    >
      Download {file.name} to open it with a program on your device.
    </EmptyState>
  );
}

export function MissingFile({ name }: { name: string }) {
  return (
    <EmptyState title="No file yet" icon={<InsertDriveFileOutlined />}>
      The file for {name} has not been uploaded completely.
    </EmptyState>
  );
}

export function ImageFile({ file }: { file: FileInfo }) {
  const [url] = useStableUrl(file.downloadUrl);
  const [hasFailed, setFailed] = useState(false);
  if (hasFailed) return <UnviewableFile file={file} />;
  return (
    <img
      src={url}
      alt={file.name}
      onError={() => setFailed(true)}
      className="mx-auto h-auto max-h-[80dvh] max-w-full rounded-control object-contain"
    />
  );
}
