import {
  CheckCircleOutlined,
  ErrorOutlined,
  InfoOutlined,
  Refresh,
  StopCircleOutlined,
} from "@mui/icons-material";
import { Button, CircularProgress } from "@mui/material";
import { Link } from "@/src/navigation";
import {
  type ReactNode,
  useCallback,
  useMemo,
  useSyncExternalStore,
} from "react";
import { groupBySource, placeOf, sourceHref, stateOf } from "./sources";
import { Question } from "./TutorChat";
import { TutorMarkdown } from "./TutorMarkdown";
import { TutorSources } from "./TutorSources";
import type { Step, Turn } from "./tutorApi";

const ERRORS: Record<string, string> = {
  INTERRUPTED: "The answer was interrupted.",
  TIMEOUT: "The tutor took too long to answer.",
  MODEL_UNAVAILABLE: "The tutor can't be reached at the moment.",
  CONTEXT_TOO_LONG: "This chat has become too long for the tutor.",
  REFUSED: "The tutor can't answer this question.",
};

/** One question with its answer. */
export function TutorTurn({
  turn,
  text,
  isFollowed,
  isLost,
  courseId,
  onNavigate,
  onAskAgain,
  onNewChat,
}: {
  turn: Turn;
  /** The answer so far, while the turn is running. */
  text: string;
  /** We still receive events: the answer, and then the check of the sources. */
  isFollowed: boolean;
  /** The connection to the running answer was lost. */
  isLost: boolean;
  courseId: string | null;
  onNavigate?: () => void;
  onAskAgain?: () => void;
  onNewChat: () => void;
}) {
  const { status, steps, citations } = turn;
  const isRunning = status === "RUNNING";
  const sources = useMemo(() => groupBySource(citations), [citations]);

  const renderCitation = useCallback(
    (number: number, occurrence: number): ReactNode => {
      const cited = sources.find((source) => source.number === number);
      if (!cited) {
        // The list of sources comes with the end of the answer.
        return isRunning ? <Marker>…</Marker> : null;
      }
      const { label, source, uses } = cited;
      const use = uses[Math.min(occurrence, uses.length - 1)];
      const state = stateOf([use]);
      const isDoubtful = state === "partial" || state === "unsupported";
      const marker = (
        <Marker isDoubtful={isDoubtful}>
          {label}
          {isDoubtful && "?"}
        </Marker>
      );
      const href = source && sourceHref(source, courseId);
      if (!href) return marker;
      return (
        <Link
          href={href}
          onClick={onNavigate}
          aria-label={`Source ${label}: ${source.mediaRecordName}, ${placeOf(source)}${
            isDoubtful ? ". May not support this statement" : ""
          }`}
          className="hover:underline"
        >
          {marker}
        </Link>
      );
    },
    [sources, courseId, isRunning, onNavigate],
  );

  const answer = isRunning ? text : (turn.answer ?? "");
  const hasSearched = steps.some(({ tool }) => tool === "search_materials");

  return (
    <>
      <Question text={turn.question} />
      <div className="flex min-w-0 flex-col gap-3">
        {!isRunning && steps.length > 0 && <PastSteps steps={steps} />}
        {answer && (
          <TutorMarkdown
            text={answer}
            renderCitation={renderCitation}
            onNavigate={onNavigate}
          />
        )}
        {isRunning && (
          <Activity steps={steps} hasText={!!text} isLost={isLost} />
        )}
        {!isRunning && turn.truncated && (
          <Note icon={<InfoOutlined fontSize="small" color="warning" />}>
            The answer was too long and ends in the middle. Ask for the rest, or
            for a shorter answer.
          </Note>
        )}
        <TutorSources
          sources={sources}
          courseId={courseId}
          isChecking={isFollowed && !isRunning}
          onNavigate={onNavigate}
        />
        {status === "COMPLETED" && sources.length === 0 && hasSearched && (
          <Note icon={<InfoOutlined fontSize="small" color="warning" />}>
            This answer is not based on the course material.
          </Note>
        )}
        {status === "STOPPED" && (
          <Note
            icon={<StopCircleOutlined fontSize="small" />}
            action={onAskAgain && <AskAgain onClick={onAskAgain} />}
          >
            Stopped before the end.
          </Note>
        )}
        {status === "FAILED" && (
          <Note
            icon={<ErrorOutlined fontSize="small" color="error" />}
            action={
              turn.error === "CONTEXT_TOO_LONG" ? (
                <Button size="small" variant="outlined" onClick={onNewChat}>
                  Ask in a new chat
                </Button>
              ) : (
                turn.error !== "REFUSED" &&
                onAskAgain && <AskAgain onClick={onAskAgain} />
              )
            }
          >
            {ERRORS[turn.error ?? ""] ?? "The tutor could not answer."}
          </Note>
        )}
        {isFollowed && !isRunning && (
          <span role="status" className="sr-only">
            The answer is complete.
          </span>
        )}
      </div>
    </>
  );
}

function Marker({
  isDoubtful = false,
  children,
}: {
  isDoubtful?: boolean;
  children: ReactNode;
}) {
  return (
    <span
      className={`mx-0.5 inline-block rounded-md px-1.5 text-[13px]/5 font-bold ${
        isDoubtful
          ? "bg-warning-soft text-warning"
          : "bg-primary-soft text-primary"
      }`}
    >
      {children}
    </span>
  );
}

function Note({
  icon,
  action,
  children,
}: {
  icon: ReactNode;
  action?: ReactNode;
  children: ReactNode;
}) {
  return (
    <div className="flex flex-wrap items-center gap-x-3 gap-y-2 text-sm text-fg-muted">
      <span className="flex min-w-0 items-center gap-1.5">
        {icon}
        {children}
      </span>
      {action}
    </div>
  );
}

function AskAgain({ onClick }: { onClick: () => void }) {
  return (
    <Button
      size="small"
      variant="outlined"
      startIcon={<Refresh />}
      onClick={onClick}
    >
      Ask again
    </Button>
  );
}

/** What a step does, in the present for running and the past for others. */
function describe({ tool, detail, state }: Step) {
  const isRunning = state === "RUNNING";
  switch (tool) {
    case "search_materials":
      return `${isRunning ? "Searching" : "Searched"} the course material${
        detail ? ` for “${detail}”` : ""
      }`;
    case "read_source":
      return isRunning ? "Reading a source" : "Read a source";
    case "list_contents":
      return isRunning
        ? "Looking through the course contents"
        : "Looked through the course contents";
    case "get_my_progress":
      return isRunning ? "Looking at your progress" : "Looked at your progress";
    case "get_my_code":
      return isRunning ? "Reading your code" : "Read your last submitted code";
    case "platform_help":
      return isRunning
        ? "Looking up how MEITREX works"
        : "Looked up how MEITREX works";
    default:
      return isRunning ? "Working" : "Did something else";
  }
}

const subscribeToConnection = (listener: () => void) => {
  window.addEventListener("online", listener);
  window.addEventListener("offline", listener);
  return () => {
    window.removeEventListener("online", listener);
    window.removeEventListener("offline", listener);
  };
};

/** What the tutor is doing right now. */
function Activity({
  steps,
  hasText,
  isLost,
}: {
  steps: readonly Step[];
  hasText: boolean;
  isLost: boolean;
}) {
  const isOnline = useSyncExternalStore(
    subscribeToConnection,
    () => navigator.onLine,
  );
  const step = steps.find(({ state }) => state === "RUNNING");
  const activity =
    !isOnline || isLost
      ? "The connection was lost. The answer appears as soon as it is back"
      : step
        ? describe(step)
        : hasText
          ? "Writing"
          : "Thinking";

  return (
    <p role="status" className="flex items-center gap-2 text-sm text-fg-muted">
      <CircularProgress size={14} aria-hidden sx={{ flex: "none" }} />
      <span className="min-w-0 wrap-anywhere">{activity}…</span>
    </p>
  );
}

function PastSteps({ steps }: { steps: readonly Step[] }) {
  return (
    <details className="text-sm text-fg-muted">
      <summary className="w-fit cursor-pointer rounded-control py-1.5 max-wide:min-h-tap max-wide:py-3">
        How the tutor found the answer
      </summary>
      <ul className="mt-1 flex flex-col gap-1.5">
        {steps.map((step) => (
          <li key={step.id} className="flex items-start gap-1.5">
            {step.state === "FAILED" ? (
              <ErrorOutlined fontSize="small" color="warning" />
            ) : (
              <CheckCircleOutlined fontSize="small" />
            )}
            <span className="min-w-0 wrap-anywhere">
              {describe(step)}
              {step.state === "FAILED" && ", without success"}
            </span>
          </li>
        ))}
      </ul>
    </details>
  );
}
