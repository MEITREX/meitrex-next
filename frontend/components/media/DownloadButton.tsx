import { Download } from "@mui/icons-material";
import { Button, type ButtonProps } from "@mui/material";

/**
 * What a link needs to save a file. It opens a new tab, because the storage
 * answers with a page of its own if the address has expired.
 */
export function downloadLink(attachmentUrl: string | null | undefined) {
  return {
    href: attachmentUrl ?? undefined,
    target: "_blank",
    rel: "noreferrer",
    disabled: !attachmentUrl,
  };
}

/** Saves a file under its name. */
export function DownloadButton({
  file,
  variant = "outlined",
}: {
  file: { readonly attachmentUrl?: string | null };
  variant?: ButtonProps["variant"];
}) {
  return (
    <Button
      variant={variant}
      startIcon={<Download />}
      {...downloadLink(file.attachmentUrl)}
    >
      Download
    </Button>
  );
}
