import { toRequestError } from "@/src/request";
import { useUnsavedGuard } from "@/components/assignment/shared/useUnsavedGuard";
import { Close, Refresh, UploadFileOutlined } from "@mui/icons-material";
import { IconButton, LinearProgress } from "@mui/material";
import { useRef, useState } from "react";
import { uploadFile, type UploadTarget } from "./uploadFile";
import { describeRules, problemWith, type UploadRules } from "./useUploadRules";

type Upload = {
  key: number;
  file: File;
  progress: number;
  /** Set when it failed. */
  error?: string;
  /** False if trying the same file again can't help. */
  canRetry: boolean;
  controller: AbortController;
};

let lastKey = 0;

/** Takes files by button or drag and drop, and uploads one after the other. */
export function UploadArea({
  target,
  rules,
  label,
  onUploaded,
}: {
  target: UploadTarget;
  rules: UploadRules;
  label: string;
  /** Called after each file, also after a failed one, to load the list. */
  onUploaded: () => Promise<void>;
}) {
  const [uploads, setUploads] = useState<Upload[]>([]);
  const [isDragging, setDragging] = useState(false);
  const queueRef = useRef<Promise<void>>(Promise.resolve());

  useUnsavedGuard(
    uploads.some(({ error }) => !error),
    "Files are still being uploaded.",
  );

  const change = (key: number, values: Partial<Upload>) =>
    setUploads((old) =>
      old.map((upload) =>
        upload.key === key ? { ...upload, ...values } : upload,
      ),
    );
  const drop = (key: number) =>
    setUploads((old) => old.filter((upload) => upload.key !== key));

  function enqueue(upload: Upload) {
    queueRef.current = queueRef.current.then(async () => {
      const { key, file, controller } = upload;
      if (controller.signal.aborted) return;
      try {
        await uploadFile(
          file,
          target,
          (progress) => change(key, { progress }),
          controller.signal,
        );
        drop(key);
      } catch (cause) {
        if (controller.signal.aborted) return;
        const { message, code } = toRequestError(cause);
        change(key, {
          error: message,
          canRetry: ![
            "DEADLINE_PASSED",
            "NOT_AVAILABLE",
            "ALREADY_GRADED",
          ].includes(code ?? ""),
        });
      }
      // a failed reload must not stop the files that follow
      await onUploaded().catch(() => {});
    });
  }

  function add(files: Iterable<File>) {
    const added = [...files].map((file): Upload => {
      const error = problemWith(file, rules);
      return {
        key: ++lastKey,
        file,
        progress: 0,
        error,
        canRetry: !error,
        controller: new AbortController(),
      };
    });
    setUploads((old) => [...old, ...added]);
    added.filter(({ error }) => !error).forEach(enqueue);
  }

  function retry(upload: Upload) {
    const again = { ...upload, error: undefined, progress: 0 };
    change(upload.key, again);
    enqueue(again);
  }

  function cancel({ key, controller }: Upload) {
    controller.abort();
    drop(key);
  }

  const hint = describeRules(rules);

  return (
    <div className="flex flex-col gap-2">
      {uploads.length > 0 && (
        <ul className="flex flex-col gap-2" aria-label="Uploads">
          {uploads.map((upload) => {
            const { key, file, progress, error, canRetry } = upload;
            return (
              <li
                key={key}
                className={`flex items-center gap-1 rounded-box py-2 pr-2 pl-4 ${error ? "bg-error-soft" : "bg-surface-muted"}`}
              >
                <div className="min-w-0 grow">
                  <p className="truncate font-medium">{file.name}</p>
                  {error ? (
                    <p role="alert" className="text-sm wrap-anywhere">
                      Not uploaded. {error}
                    </p>
                  ) : (
                    <>
                      <p className="mb-1 text-[13px] text-fg-muted">
                        {progress === 0
                          ? "Waiting"
                          : progress < 1
                            ? `${Math.round(progress * 100)} %`
                            : "Checking the file"}
                      </p>
                      <LinearProgress
                        aria-label={`Upload of ${file.name}`}
                        variant={
                          progress > 0 && progress < 1
                            ? "determinate"
                            : "indeterminate"
                        }
                        value={progress * 100}
                      />
                    </>
                  )}
                </div>
                {error && canRetry && (
                  <IconButton
                    aria-label={`Upload ${file.name} again`}
                    onClick={() => retry(upload)}
                  >
                    <Refresh />
                  </IconButton>
                )}
                {(error || progress < 1) && (
                  <IconButton
                    aria-label={
                      error
                        ? `Dismiss ${file.name}`
                        : `Cancel upload of ${file.name}`
                    }
                    onClick={() => cancel(upload)}
                  >
                    <Close />
                  </IconButton>
                )}
              </li>
            );
          })}
        </ul>
      )}

      <label
        onDragOver={(event) => {
          event.preventDefault();
          setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={(event) => {
          event.preventDefault();
          setDragging(false);
          add(event.dataTransfer.files);
        }}
        className={`flex min-h-24 cursor-pointer flex-col items-center justify-center gap-1 rounded-box border-2 border-dashed px-4 py-4 text-center hover:bg-surface-hover has-focus-visible:outline-3 has-focus-visible:outline-focus ${isDragging ? "border-primary bg-primary-soft" : "border-line-control"}`}
      >
        <UploadFileOutlined color="primary" />
        <span className="font-medium text-primary">{label}</span>
        {hint && <span className="text-[13px] text-fg-muted">{hint}</span>}
        <input
          type="file"
          multiple
          accept={rules.types.map((type) => `.${type}`).join(",") || undefined}
          className="sr-only"
          onChange={(event) => {
            add(event.target.files ?? []);
            // so that the same file can be chosen again
            event.target.value = "";
          }}
        />
      </label>
    </div>
  );
}
