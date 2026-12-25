import { RequestError, toRequestError } from "@/src/request";

/** How files get into one place, for example the hand-in of a student. */
export type UploadTarget = {
  /** Creates the entry; each call answers with a new address to upload to. */
  create: (
    name: string,
    fileSize: number,
  ) => Promise<{ id: string; uploadUrl: string }>;
  /** Tells the server that the file is there; it then checks the file. */
  confirm: (fileId: string) => Promise<unknown>;
  remove: (fileId: string) => Promise<unknown>;
};

const CONFIRM_ATTEMPTS = 3;
const CONFIRM_WAIT_MS = 2_000;

/** Not `fetch`, because that reports no progress. */
function put(
  url: string,
  file: File,
  onProgress: (share: number) => void,
  signal: AbortSignal,
) {
  return new Promise<void>((resolve, reject) => {
    if (signal.aborted) return reject(new RequestError("Cancelled"));
    const request = new XMLHttpRequest();
    request.open("PUT", url);
    request.setRequestHeader(
      "Content-Type",
      file.type || "application/octet-stream",
    );
    request.upload.onprogress = ({ loaded, total, lengthComputable }) => {
      if (lengthComputable && total > 0) onProgress(loaded / total);
    };
    request.onload = () =>
      request.status >= 200 && request.status < 300
        ? resolve()
        : reject(
            new RequestError(
              `The file could not be stored (error ${request.status}). Please try again.`,
            ),
          );
    request.onerror = () =>
      reject(
        new RequestError(
          "The upload was interrupted. Check your connection and try again.",
        ),
      );
    request.onabort = () => reject(new RequestError("Cancelled"));
    signal.addEventListener("abort", () => request.abort(), { once: true });
    request.send(file);
  });
}

/** The file is stored already, so a lost connection is worth another try. */
async function confirmUpload(target: UploadTarget, fileId: string) {
  for (let attempt = 1; ; attempt++) {
    try {
      await target.confirm(fileId);
      return;
    } catch (cause) {
      const error = toRequestError(cause);
      if (error.code === "UPLOAD_NOT_FOUND") {
        // the entry would stay in the list without a file
        await target.remove(fileId).catch(() => {});
        throw error;
      }
      if (!error.isConnectionProblem) throw error;
      if (attempt === CONFIRM_ATTEMPTS) {
        throw new RequestError(
          "The file was sent, but the server did not answer. Reload the page in a minute to see whether it has arrived.",
        );
      }
      await new Promise((resolve) => setTimeout(resolve, CONFIRM_WAIT_MS));
    }
  }
}

/** Uploads one file. Whatever fails leaves no empty entry behind. */
export async function uploadFile(
  file: File,
  target: UploadTarget,
  onProgress: (share: number) => void,
  signal: AbortSignal,
) {
  const { id, uploadUrl } = await target.create(file.name, file.size);
  try {
    await put(uploadUrl, file, onProgress, signal);
  } catch (error) {
    await target.remove(id).catch(() => {});
    throw error;
  }
  await confirmUpload(target, id);
}
