import type { AiStatusQuery } from "@/__generated__/AiStatusQuery.graphql";
import type { AiStatusRebuildMutation } from "@/__generated__/AiStatusRebuildMutation.graphql";
import type { AiStatusRetryMutation } from "@/__generated__/AiStatusRetryMutation.graphql";
import { failureText, warningText } from "@/components/media/processingText";
import { ErrorState } from "@/components/ui/ErrorState";
import { LoadingState } from "@/components/ui/LoadingState";
import { useConfirmation } from "@/src/useConfirmation";
import {
  CheckCircleOutlined,
  ErrorOutlined,
  Refresh,
  RemoveCircleOutlined,
} from "@mui/icons-material";
import { Alert, Button, LinearProgress } from "@mui/material";
import { type ReactNode, Suspense, useState, useTransition } from "react";
import { ErrorBoundary } from "react-error-boundary";
import { graphql, useLazyLoadQuery, useMutation } from "react-relay";
import { humanize } from "./catalogue";
import { Link } from "@/src/navigation";
import { errorText } from "@/src/request";
import { Disclosure } from "./SettingsSection";

const SHOWN_PROBLEMS = 20;

/** Models, queue and failed files; loaded when an administrator opens it. */
export function AiStatus() {
  const [isOpen, setOpen] = useState(false);
  const [fetchKey, setFetchKey] = useState(0);
  const refresh = () => setFetchKey((key) => key + 1);

  return (
    <Disclosure
      id="ai-status"
      title="AI status"
      description="Models in use, processing of files, search index"
      isOpen={isOpen}
      onToggle={() => setOpen(!isOpen)}
    >
      <ErrorBoundary
        // Relay remembers the error of a query until its fetch key changes.
        onReset={refresh}
        fallbackRender={({ error, resetErrorBoundary }) => (
          <ErrorState message={errorText(error)} onRetry={resetErrorBoundary} />
        )}
      >
        <Suspense fallback={<LoadingState />}>
          <Status fetchKey={fetchKey} onRefresh={refresh} />
        </Suspense>
      </ErrorBoundary>
    </Disclosure>
  );
}

function Status({
  fetchKey,
  onRefresh,
}: {
  fetchKey: number;
  onRefresh: () => void;
}) {
  const [isRefreshing, startTransition] = useTransition();
  const refresh = () => startTransition(onRefresh);

  const { aiStatus, aiProcessingProblems } = useLazyLoadQuery<AiStatusQuery>(
    graphql`
      query AiStatusQuery {
        aiStatus {
          roles {
            role
            model
            available
            lastError
            tokensToday
          }
          queued
          running
          failed
          docprocReachable
          indexRebuildProgress
          tokensLastDay
          tokenLimit
          topCourses {
            courseId
            title
            tokensLastDay
            tokenLimit
          }
        }
        aiProcessingProblems {
          mediaRecordId
          name
          failure
          warnings
          canRetry
        }
      }
    `,
    {},
    { fetchPolicy: "network-only", fetchKey },
  );

  return (
    <div className="flex flex-col gap-6 border-t border-line py-4">
      <section className="flex flex-col gap-1">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h3 className="font-medium">Models</h3>
          <Button
            size="small"
            startIcon={<Refresh />}
            loading={isRefreshing}
            onClick={refresh}
          >
            Refresh
          </Button>
        </div>
        <ul className="divide-y divide-line">
          {aiStatus.roles.map(
            ({ role, model, available, lastError, tokensToday }) => (
              <li key={role} className="py-2.5">
                <div className="flex flex-wrap items-center gap-x-4 gap-y-0.5">
                  <span className="w-32 font-medium">{humanize(role)}</span>
                  <span className="min-w-0 grow font-mono text-sm wrap-anywhere">
                    {model ?? (
                      <span className="font-sans text-fg-muted">
                        No model set
                      </span>
                    )}
                  </span>
                  <State
                    state={available ? "ok" : model ? "problem" : "off"}
                    label={available ? "Ready" : model ? "Failing" : "Not used"}
                  />
                </div>
                <p className="text-[13px] text-fg-muted wrap-anywhere">
                  {tokensToday.toLocaleString("en")} tokens today
                  {lastError && (
                    <span className="block text-error">
                      Last error: {lastError}
                    </span>
                  )}
                </p>
              </li>
            ),
          )}
        </ul>
      </section>

      <TokenUse status={aiStatus} />

      <section className="flex flex-col gap-2">
        <h3 className="font-medium">Processing of files</h3>
        <div className="flex flex-wrap gap-x-6 gap-y-1">
          <span>{aiStatus.running} running</span>
          <span>{aiStatus.queued} waiting</span>
          <span>{aiStatus.failed} failed</span>
          <State
            state={aiStatus.docprocReachable ? "ok" : "problem"}
            label={
              aiStatus.docprocReachable
                ? "Document service reachable"
                : "Document service not reachable"
            }
          />
        </div>
        <Problems problems={aiProcessingProblems} onRetried={refresh} />
      </section>

      <SearchIndex
        progress={aiStatus.indexRebuildProgress}
        onStarted={refresh}
      />
    </div>
  );
}

function TokenUse({
  status: { tokensLastDay, tokenLimit, topCourses },
}: {
  status: AiStatusQuery["response"]["aiStatus"];
}) {
  return (
    <section className="flex flex-col gap-2">
      <h3 className="font-medium">Tokens in the last 24 hours</h3>
      <Use name="Whole installation" used={tokensLastDay} limit={tokenLimit} />
      {topCourses.length > 0 && (
        <>
          <div className="mt-1 text-sm text-fg-muted">
            <h4>Courses that use the most</h4>
            <p>Open a course to give it another limit.</p>
          </div>
          <ul className="flex flex-col gap-2">
            {topCourses.map((course) => (
              <li key={course.courseId}>
                <Use
                  name={course.title ?? "Deleted course"}
                  href={
                    course.title
                      ? `/courses/${course.courseId}/settings#ai`
                      : undefined
                  }
                  used={course.tokensLastDay}
                  limit={course.tokenLimit}
                />
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}

function Use({
  name,
  href,
  used,
  limit,
}: {
  name: string;
  href?: string;
  used: number;
  /** Null if there is none. */
  limit: number | null | undefined;
}) {
  const isUsedUp = limit != null && used >= limit;
  return (
    <div className="max-w-xl text-sm">
      <div className="flex flex-wrap justify-between gap-x-4">
        <span className="min-w-0 wrap-anywhere">
          {href ? <Link href={href}>{name}</Link> : name}
        </span>
        <span className={isUsedUp ? "text-error" : "text-fg-muted"}>
          {used.toLocaleString("en")}
          {limit != null ? ` of ${limit.toLocaleString("en")}` : ", no limit"}
          {isUsedUp && ", used up"}
        </span>
      </div>
      {limit != null && (
        <LinearProgress
          variant="determinate"
          color={isUsedUp ? "error" : "primary"}
          value={Math.min(100, (used / limit) * 100)}
          aria-label={`Tokens used: ${name}`}
        />
      )}
    </div>
  );
}

function Problems({
  problems,
  onRetried,
}: {
  problems: AiStatusQuery["response"]["aiProcessingProblems"];
  onRetried: () => void;
}) {
  const [showAll, setShowAll] = useState(false);
  const [error, setError] = useState<string>();
  const [retry, isRetrying] = useMutation<AiStatusRetryMutation>(graphql`
    mutation AiStatusRetryMutation($mediaRecordId: UUID!) {
      retryAiProcessing(mediaRecordId: $mediaRecordId) {
        state
      }
    }
  `);

  if (problems.length === 0) {
    return <p className="text-sm text-fg-muted">No file has problems.</p>;
  }

  const shown = showAll ? problems : problems.slice(0, SHOWN_PROBLEMS);
  return (
    <>
      {error && <Alert severity="error">{error}</Alert>}
      <ul className="divide-y divide-line">
        {shown.map(({ mediaRecordId, name, failure, warnings, canRetry }) => (
          <li
            key={mediaRecordId}
            className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1 py-2.5"
          >
            <div className="min-w-0 flex-1 basis-60 wrap-anywhere">
              {name || "Unnamed file"}
              {failure && (
                <>
                  <p className="text-sm text-error">{failureText(failure)}</p>
                  <p className="font-mono text-[13px] text-fg-muted">
                    {failure}
                  </p>
                </>
              )}
              {warnings.map((warning) => (
                <p key={warning} className="text-sm text-fg-muted">
                  {warningText(warning) ?? warning}
                </p>
              ))}
            </div>
            {canRetry && (
              <Button
                size="small"
                variant="outlined"
                disabled={isRetrying}
                onClick={() => {
                  setError(undefined);
                  retry({
                    variables: { mediaRecordId },
                    onCompleted: onRetried,
                    onError: (problem) => setError(errorText(problem)),
                  });
                }}
              >
                Try again
              </Button>
            )}
          </li>
        ))}
      </ul>
      {shown.length < problems.length && (
        <Button onClick={() => setShowAll(true)} sx={{ alignSelf: "start" }}>
          Show all {problems.length} files
        </Button>
      )}
    </>
  );
}

function SearchIndex({
  progress,
  onStarted,
}: {
  progress: number | null | undefined;
  onStarted: () => void;
}) {
  const confirm = useConfirmation();
  const [error, setError] = useState<string>();
  const [rebuild, isStarting] = useMutation<AiStatusRebuildMutation>(graphql`
    mutation AiStatusRebuildMutation {
      rebuildSearchIndex {
        indexRebuildProgress
      }
    }
  `);

  const start = async () => {
    const isConfirmed = await confirm({
      title: "Rebuild the search index?",
      message:
        "All texts are sent to the embedding model again, which can take long and uses many tokens.",
    });
    if (!isConfirmed) return;
    setError(undefined);
    rebuild({
      variables: {},
      onCompleted: onStarted,
      onError: (problem) => setError(errorText(problem)),
    });
  };

  return (
    <section className="flex flex-col items-start gap-2">
      <h3 className="font-medium">Search index</h3>
      {error && <Alert severity="error">{error}</Alert>}
      {progress == null ? (
        <Button variant="outlined" loading={isStarting} onClick={start}>
          Rebuild search index
        </Button>
      ) : (
        <div className="w-full max-w-sm text-sm">
          Being rebuilt, {Math.round(progress * 100)}% done
          <LinearProgress
            variant="determinate"
            value={progress * 100}
            aria-label="Progress of the new search index"
          />
        </div>
      )}
    </section>
  );
}

const states: Record<"ok" | "problem" | "off", [string, ReactNode]> = {
  ok: ["text-success", <CheckCircleOutlined key="ok" fontSize="small" />],
  problem: ["text-error", <ErrorOutlined key="problem" fontSize="small" />],
  off: ["text-fg-muted", <RemoveCircleOutlined key="off" fontSize="small" />],
};

function State({
  state,
  label,
}: {
  state: keyof typeof states;
  label: string;
}) {
  const [color, icon] = states[state];
  return (
    <span className={`inline-flex items-center gap-1.5 text-sm ${color}`}>
      {icon}
      {label}
    </span>
  );
}
