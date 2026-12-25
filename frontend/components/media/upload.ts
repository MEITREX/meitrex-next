import type { uploadAddressMutation } from "@/__generated__/uploadAddressMutation.graphql";
import type { uploadConfirmMutation } from "@/__generated__/uploadConfirmMutation.graphql";
import { useCallback, useEffect } from "react";
import { graphql } from "react-relay";
import { formatFileSize } from "./format";
import { RequestError, toRequestError, useRequest } from "@/src/request";
import { usePublicSettings } from "@/src/publicSettings";

const ADDRESS_EXPIRED = "UPLOAD_ADDRESS_EXPIRED";
const NEEDS_NEW_ADDRESS = new Set([ADDRESS_EXPIRED, "UPLOAD_ADDRESS_USED"]);

/** Types that some systems do not know, so that the browser gives none. */
const TYPES_BY_ENDING: Record<string, string> = {
  pdf: "application/pdf",
  doc: "application/msword",
  docx: "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
  ppt: "application/vnd.ms-powerpoint",
  pptx: "application/vnd.openxmlformats-officedocument.presentationml.presentation",
  xls: "application/vnd.ms-excel",
  xlsx: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
  odt: "application/vnd.oasis.opendocument.text",
  odp: "application/vnd.oasis.opendocument.presentation",
  ods: "application/vnd.oasis.opendocument.spreadsheet",
  mp4: "video/mp4",
  m4v: "video/mp4",
  mov: "video/quicktime",
  webm: "video/webm",
  mp3: "audio/mpeg",
  m4a: "audio/mp4",
  wav: "audio/wav",
  ogg: "audio/ogg",
};

export const endingOf = (name: string) =>
  /\.([^.]+)$/.exec(name.trim())?.[1].toLowerCase() ?? "";

export function contentTypeOf(file: File) {
  return (
    file.type ||
    TYPES_BY_ENDING[endingOf(file.name)] ||
    "application/octet-stream"
  );
}

type SendOptions = {
  /** Gets the share that has been sent, from 0 to 1. */
  onProgress: (fraction: number) => void;
  signal: AbortSignal;
};

/** `fetch` can't report the progress of an upload, so this uses the old way. */
function put(url: string, file: File, { onProgress, signal }: SendOptions) {
  return new Promise<void>((resolve, reject) => {
    signal.throwIfAborted();
    const request = new XMLHttpRequest();
    const abort = () => request.abort();
    signal.addEventListener("abort", abort);

    request.upload.onprogress = ({ lengthComputable, loaded, total }) => {
      if (lengthComputable) onProgress(loaded / total);
    };
    request.onload = () => {
      if (request.status < 300) resolve();
      else if (request.status === 403) {
        reject(
          new RequestError(
            "The upload has expired. Please try again.",
            ADDRESS_EXPIRED,
          ),
        );
      } else {
        reject(new RequestError("The storage did not accept the file."));
      }
    };
    request.onerror = () =>
      reject(
        new RequestError(
          "The connection was lost during the upload. Please try again.",
        ),
      );
    request.onabort = () => reject(signal.reason);
    request.onloadend = () => signal.removeEventListener("abort", abort);

    request.open("PUT", url);
    request.setRequestHeader("Content-Type", contentTypeOf(file));
    request.send(file);
  });
}

/**
 * Sends a file for a media record: to the storage, then a message to the
 * server, which checks the file. Each address works for one upload only.
 */
export function useSendFile() {
  const [createAddress] = useRequest<uploadAddressMutation>(graphql`
    mutation uploadAddressMutation($id: UUID!, $fileSize: Float!) {
      createMediaRecordUpload(id: $id, fileSize: $fileSize)
    }
  `);
  const [confirm] = useRequest<uploadConfirmMutation>(graphql`
    mutation uploadConfirmMutation($id: UUID!) {
      confirmMediaRecordUpload(id: $id) {
        id
        name
        contentType
        fileSize
        downloadUrl
        attachmentUrl
        standardizedDownloadUrl
      }
    }
  `);

  return useCallback(
    async (recordId: string, file: File, options: SendOptions) => {
      for (let attempt = 1; ; attempt++) {
        try {
          const { createMediaRecordUpload: address } = await createAddress({
            id: recordId,
            fileSize: file.size,
          });
          await put(address, file, options);
          options.signal.throwIfAborted();
          await confirm({ id: recordId });
          return;
        } catch (error) {
          options.signal.throwIfAborted();
          const failure = toRequestError(error);
          if (attempt > 1 || !NEEDS_NEW_ADDRESS.has(failure.code ?? "")) {
            throw failure;
          }
          options.onProgress(0);
        }
      }
    },
    [createAddress, confirm],
  );
}

/** Tells before a long upload what the server would say after it. */
export function useFileCheck() {
  const values = usePublicSettings();
  const maxSize = values.number("media.material.max-size-mb");
  const endings = values.list("media.material.file-types");

  return {
    /** For the file dialog; undefined allows every file. */
    accept: endings.length
      ? endings.map((ending) => `.${ending}`).join(",")
      : undefined,
    /** One sentence on what is allowed. */
    rules: [
      endings.length > 0 && `Allowed: ${endings.join(", ")}.`,
      maxSize && `At most ${formatFileSize(maxSize * 1024 ** 2)} per file.`,
    ]
      .filter(Boolean)
      .join(" "),
    /** The reason why the file can't be used, or null. */
    check({ name, size }: File) {
      if (size === 0) return "The file is empty.";
      if (endings.length > 0 && !endings.includes(endingOf(name))) {
        return `Files of this type are not allowed. Allowed: ${endings.join(", ")}.`;
      }
      if (maxSize && size > maxSize * 1024 ** 2) {
        return `The file is too large (${formatFileSize(size)}). At most ${formatFileSize(maxSize * 1024 ** 2)} are allowed.`;
      }
      return null;
    },
  };
}

/** Lets the browser ask before the page is closed during an upload. */
export function useLeaveWarning(isActive: boolean) {
  useEffect(() => {
    if (!isActive) return;
    const warn = (event: BeforeUnloadEvent) => event.preventDefault();
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [isActive]);
}
