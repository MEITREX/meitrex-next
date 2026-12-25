import type {
  StaffFilesQuery,
  StaffFilesQuery$data,
} from "@/__generated__/StaffFilesQuery.graphql";
import type { StaffFilesRetryMutation } from "@/__generated__/StaffFilesRetryMutation.graphql";
import { MediaRecordIcon } from "@/components/MediaRecordIcon";
import { Card } from "@/components/ui/Card";
import { LoadingState } from "@/components/ui/LoadingState";
import { useConfirmation } from "@/src/useConfirmation";
import {
  CheckCircleOutlined,
  ErrorOutlined,
  Refresh,
  UploadFileOutlined,
  WarningAmberOutlined,
} from "@mui/icons-material";
import { Button, CircularProgress, LinearProgress } from "@mui/material";
import {
  type ReactNode,
  Suspense,
  useCallback,
  useEffect,
  useEffectEvent,
  useRef,
  useState,
} from "react";
import { ErrorBoundary } from "react-error-boundary";
import toast from "react-hot-toast";
import {
  fetchQuery,
  graphql,
  useLazyLoadQuery,
  useRelayEnvironment,
} from "react-relay";
import { formatClock, formatFileSize } from "./format";
import { failureText, warningText } from "./processingText";
import { toRequestError, useRequest } from "@/src/request";
import { endingOf, useFileCheck, useLeaveWarning, useSendFile } from "./upload";

type FileRecord = NonNullable<
  NonNullable<StaffFilesQuery$data["findContentsByIds"][number]>["mediaRecords"]
>[number];

const POLL_INTERVAL = 10_000;

type Props = {
  contentId: string;
  courseId: string;
  /** A file was replaced, or its processing has ended. */
  onChanged: () => void;
};

/** For staff: size and processing of the files, and replacing them. */
export function StaffFiles(props: Props) {
  return (
    <section>
      <h2 className="mb-2 text-[19px]/6 font-medium">Files</h2>
      <ErrorBoundary
        fallback={
          <p className="text-fg-muted">
            The state of the files can&apos;t be shown at the moment.
          </p>
        }
      >
        <Suspense fallback={<LoadingState />}>
          <Files {...props} />
        </Suspense>
      </ErrorBoundary>
    </section>
  );
}

const query = graphql`
  query StaffFilesQuery($id: UUID!) {
    findContentsByIds(ids: [$id]) {
      id
      ... on MediaContent {
        mediaRecords {
          id
          type
          name
          fileSize
          pageCount
          durationSeconds
          aiProcessingProgress {
            state
            queuePosition
            failure
            warnings
            canRetry
          }
        }
      }
    }
  }
`;

const isRunning = ({ aiProcessingProgress: { state } }: FileRecord) =>
  state === "ENQUEUED" || state === "PROCESSING";

function Files({ contentId, onChanged }: Props) {
  const environment = useRelayEnvironment();
  const { findContentsByIds } = useLazyLoadQuery<StaffFilesQuery>(
    query,
    { id: contentId },
    { fetchPolicy: "store-and-network" },
  );
  const records = findContentsByIds.at(0)?.mediaRecords ?? [];

  // The server has no subscription for this, so it is asked now and then.
  const runningCount = records.filter(isRunning).length;
  const poll = useCallback(() => {
    fetchQuery<StaffFilesQuery>(environment, query, { id: contentId })
      .toPromise()
      // The next round tries again.
      .catch(() => {});
  }, [environment, contentId]);
  useEffect(() => {
    if (runningCount === 0) return;
    const interval = setInterval(poll, POLL_INTERVAL);
    return () => clearInterval(interval);
  }, [runningCount, poll]);

  // Finished files have new segments and maybe a PDF version.
  const lastCount = useRef(runningCount);
  const notifyChanged = useEffectEvent(onChanged);
  useEffect(() => {
    if (runningCount < lastCount.current) notifyChanged();
    lastCount.current = runningCount;
  }, [runningCount]);

  return (
    <ul className="flex flex-col gap-3">
      {records.map((record) => (
        <FileItem
          key={record.id}
          record={record}
          onReplaced={() => {
            poll();
            onChanged();
          }}
        />
      ))}
    </ul>
  );
}

function FileItem({
  record,
  onReplaced,
}: {
  record: FileRecord;
  onReplaced: () => void;
}) {
  const { type, name, fileSize, pageCount, durationSeconds } = record;
  const details = [
    fileSize != null ? formatFileSize(fileSize) : "No file yet",
    pageCount != null && `${pageCount} ${pageCount === 1 ? "page" : "pages"}`,
    durationSeconds != null && formatClock(durationSeconds),
  ].filter(Boolean);

  return (
    <Card as="li" className="flex flex-col gap-3">
      <div className="flex items-start gap-3">
        <MediaRecordIcon type={type} />
        <div className="min-w-0 grow">
          <h3 className="font-medium wrap-anywhere">{name}</h3>
          <p className="text-sm text-fg-muted">{details.join(", ")}</p>
        </div>
      </div>
      <Processing record={record} />
      <Replace record={record} onReplaced={onReplaced} />
    </Card>
  );
}

function Line({ icon, children }: { icon: ReactNode; children: ReactNode }) {
  return (
    <div className="flex items-start gap-2 text-sm">
      <span className="flex h-5 flex-none items-center">{icon}</span>
      <span className="min-w-0 wrap-anywhere">{children}</span>
    </div>
  );
}

/** Whether search and tutor know the file yet. */
function Processing({
  record: { id, aiProcessingProgress },
}: {
  record: FileRecord;
}) {
  const { state, queuePosition, failure, warnings, canRetry } =
    aiProcessingProgress;
  const texts = warnings.map(warningText).filter((text) => text !== null);
  const [retry, isStarting] = useRequest<StaffFilesRetryMutation>(graphql`
    mutation StaffFilesRetryMutation($id: UUID!) {
      retryAiProcessing(mediaRecordId: $id) {
        state
        queuePosition
        failure
        warnings
        canRetry
      }
    }
  `);

  async function handleRetry() {
    try {
      await retry({ id }, (store) => {
        const progress = store.getRootField("retryAiProcessing");
        store.get(id)?.setLinkedRecord(progress, "aiProcessingProgress");
      });
    } catch (error) {
      toast.error(toRequestError(error).message);
    }
  }

  return (
    <div className="flex flex-col items-start gap-1.5">
      {state === "ENQUEUED" && (
        <Line icon={<CircularProgress size={16} aria-hidden />}>
          Waiting to be processed for search and tutor
          {queuePosition != null &&
            queuePosition > 0 &&
            `, ${queuePosition} in the queue before it`}
        </Line>
      )}
      {state === "PROCESSING" && (
        <Line icon={<CircularProgress size={16} aria-hidden />}>
          Being processed for search and tutor
        </Line>
      )}
      {state === "DONE" && (
        <Line icon={<CheckCircleOutlined fontSize="small" color="success" />}>
          Ready for search and tutor
        </Line>
      )}
      {failure && (
        <Line icon={<ErrorOutlined fontSize="small" color="error" />}>
          Processing failed. {failureText(failure)}
        </Line>
      )}
      {texts.map((warning) => (
        <Line
          key={warning}
          icon={<WarningAmberOutlined fontSize="small" color="warning" />}
        >
          {warning}
        </Line>
      ))}
      {canRetry && (
        <Button
          size="small"
          startIcon={<Refresh />}
          disabled={isStarting}
          onClick={handleRetry}
        >
          Process again
        </Button>
      )}
    </div>
  );
}

/** Sends a new version of the file. Progress and links to it are kept. */
function Replace({
  record: { id, name },
  onReplaced,
}: {
  record: FileRecord;
  onReplaced: () => void;
}) {
  const input = useRef<HTMLInputElement>(null);
  const confirm = useConfirmation();
  const send = useSendFile();
  const { check } = useFileCheck();
  const [upload, setUpload] = useState<{
    fraction: number;
    controller: AbortController;
  } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const ending = endingOf(name);

  useLeaveWarning(upload !== null);
  const abort = useEffectEvent(() => upload?.controller.abort());
  useEffect(() => () => abort(), []);

  async function replace(file: File) {
    const problem =
      ending && endingOf(file.name) !== ending
        ? `Choose a .${ending} file. For another type, add the file with Edit.`
        : check(file);
    setError(problem);
    if (problem) return;
    const isSure = await confirm({
      title: "Replace file",
      confirmText: "Replace",
      message: `Replace “${name}” by “${file.name}”? Everybody sees the new file from then on.`,
    });
    if (!isSure) return;

    const controller = new AbortController();
    setUpload({ fraction: 0, controller });
    try {
      await send(id, file, {
        signal: controller.signal,
        onProgress: (fraction) => setUpload({ fraction, controller }),
      });
      toast.success("The file was replaced.");
      onReplaced();
    } catch (caught) {
      if (!controller.signal.aborted) setError(toRequestError(caught).message);
    } finally {
      setUpload(null);
    }
  }

  return (
    <div className="flex flex-col items-start gap-2">
      <input
        ref={input}
        type="file"
        hidden
        accept={ending ? `.${ending}` : undefined}
        onChange={(event) => {
          const file = event.target.files?.[0];
          event.target.value = "";
          if (file) void replace(file);
        }}
      />
      {upload ? (
        <div className="flex w-full items-center gap-3">
          <UploadBar name={name} fraction={upload.fraction} />
          <Button size="small" onClick={() => upload.controller.abort()}>
            Cancel
          </Button>
        </div>
      ) : (
        <Button
          size="small"
          variant="outlined"
          startIcon={<UploadFileOutlined />}
          onClick={() => input.current?.click()}
        >
          Replace file
        </Button>
      )}
      {error && (
        <p role="alert" className="text-sm text-error">
          {error}
        </p>
      )}
    </div>
  );
}

export function UploadBar({
  name,
  fraction,
}: {
  name: string;
  /** From 0 to 1. At 1 the server still checks the file. */
  fraction: number;
}) {
  const isSent = fraction >= 1;
  return (
    <div className="min-w-0 grow">
      <LinearProgress
        aria-label={`Upload of ${name}`}
        variant={isSent ? "indeterminate" : "determinate"}
        value={fraction * 100}
      />
      <p className="mt-1 text-[13px] text-fg-muted">
        {isSent ? "Checking the file…" : `${Math.floor(fraction * 100)}%`}
      </p>
    </div>
  );
}
