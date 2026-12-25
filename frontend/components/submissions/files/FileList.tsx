import {
  DeleteOutlined,
  Download,
  HourglassEmptyOutlined,
  InsertDriveFileOutlined,
} from "@mui/icons-material";
import { IconButton } from "@mui/material";
import { useState } from "react";
import { FileViewer, isViewable, type StoredFile } from "./FileViewer";
import { FullScreenDialog } from "@/components/assignment/shared/FullScreenDialog";

/** Files to read here if possible, to download, and maybe to delete. */
export function FileList({
  files,
  onDelete,
}: {
  files: readonly StoredFile[];
  /** Without it files can't be deleted. */
  onDelete?: (file: StoredFile) => void;
}) {
  const [opened, setOpened] = useState<StoredFile>();

  return (
    <>
      <ul className="flex flex-col gap-2">
        {files.map((file) => (
          <li
            key={file.id}
            className="flex items-center gap-1 rounded-box border border-line-strong bg-surface pr-2"
          >
            <FileName file={file} onOpen={setOpened} />
            {file.downloadUrl && isViewable(file) && (
              <DownloadButton name={file.name} url={file.downloadUrl} />
            )}
            {onDelete && (
              <IconButton
                aria-label={`Delete ${file.name}`}
                onClick={() => onDelete(file)}
              >
                <DeleteOutlined />
              </IconButton>
            )}
          </li>
        ))}
      </ul>

      {opened?.downloadUrl && (
        <FullScreenDialog
          title={opened.name}
          onClose={() => setOpened(undefined)}
          actions={
            <DownloadButton name={opened.name} url={opened.downloadUrl} />
          }
        >
          <FileViewer file={opened} />
        </FullScreenDialog>
      )}
    </>
  );
}

export function DownloadButton({ name, url }: { name: string; url: string }) {
  return (
    <IconButton
      aria-label={`Download ${name}`}
      component="a"
      href={url}
      target="_blank"
      rel="noreferrer"
    >
      <Download />
    </IconButton>
  );
}

/** The name opens the file here, or downloads it if we can't show it. */
function FileName({
  file,
  onOpen,
}: {
  file: StoredFile;
  onOpen: (file: StoredFile) => void;
}) {
  const classes =
    "flex min-h-tap min-w-0 grow items-center gap-3 rounded-box bg-transparent px-4 py-2 text-left";
  const name = <span className="min-w-0 wrap-anywhere">{file.name}</span>;

  if (!file.downloadUrl) {
    return (
      <span className={`${classes} text-fg-muted`}>
        <HourglassEmptyOutlined fontSize="small" />
        <span className="min-w-0">
          {name}
          <span className="block text-[13px]">Not uploaded completely</span>
        </span>
      </span>
    );
  }
  if (isViewable(file)) {
    return (
      <button
        type="button"
        onClick={() => onOpen(file)}
        className={`${classes} hover:bg-surface-hover`}
      >
        <InsertDriveFileOutlined fontSize="small" color="action" />
        {name}
      </button>
    );
  }
  return (
    <a
      href={file.downloadUrl}
      target="_blank"
      rel="noreferrer"
      className={`${classes} hover:bg-surface-hover`}
    >
      <Download fontSize="small" color="action" />
      {name}
    </a>
  );
}
