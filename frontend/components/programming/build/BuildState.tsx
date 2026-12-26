import type {
  BuildState as State,
  BuildStateFragment$key,
} from "@/__generated__/BuildStateFragment.graphql";
import {
  BlockOutlined,
  CancelOutlined,
  CheckCircleOutlined,
  CloudOffOutlined,
  HourglassEmptyOutlined,
  LayersClearOutlined,
  SyncOutlined,
  TimerOffOutlined,
} from "@mui/icons-material";
import type { ReactNode } from "react";
import { graphql, useFragment } from "react-relay";

const STATES: Record<
  State,
  { label: string; tone: string; icon: ReactNode; explanation?: string }
> = {
  QUEUED: {
    label: "Waiting",
    tone: "text-info",
    icon: <HourglassEmptyOutlined fontSize="inherit" />,
  },
  RUNNING: {
    label: "Building",
    tone: "text-info",
    icon: (
      <SyncOutlined
        fontSize="inherit"
        className="motion-safe:animate-spin motion-safe:[animation-direction:reverse]"
      />
    ),
  },
  SUCCEEDED: {
    label: "Tested",
    tone: "text-success",
    icon: <CheckCircleOutlined fontSize="inherit" />,
  },
  BUILD_FAILED: {
    label: "Build failed",
    tone: "text-error",
    icon: <CancelOutlined fontSize="inherit" />,
    explanation:
      "The code could not be built, or no test reported a result. This counts as a hand-in with 0 points.",
  },
  TIMED_OUT: {
    label: "Took too long",
    tone: "text-error",
    icon: <TimerOffOutlined fontSize="inherit" />,
    explanation:
      "The build was stopped at its time limit. An endless loop is a common reason. This counts as a hand-in with 0 points.",
  },
  ERROR: {
    label: "System error",
    tone: "text-warning",
    icon: <CloudOffOutlined fontSize="inherit" />,
    explanation:
      "The build system had a problem. This is not the fault of the code and does not count as a hand-in.",
  },
  SUPERSEDED: {
    label: "Replaced",
    tone: "text-fg-muted",
    icon: <LayersClearOutlined fontSize="inherit" />,
    explanation:
      "A newer push arrived before this one was built. It does not count as a hand-in.",
  },
  CANCELLED: {
    label: "Cancelled",
    tone: "text-fg-muted",
    icon: <BlockOutlined fontSize="inherit" />,
    explanation: "The build was cancelled. It does not count as a hand-in.",
  },
  "%future added value": {
    label: "Unknown",
    tone: "text-fg-muted",
    icon: <BlockOutlined fontSize="inherit" />,
  },
};

export const isOpen = (state: State) =>
  state === "QUEUED" || state === "RUNNING";

/**
 * What went wrong, for states in which something did. With `keepsResult` the
 * hand-in has points from an earlier build, although this one failed: only the
 * build with the hidden tests leaves them as they are.
 */
export function explain(state: State, keepsResult: boolean) {
  if (keepsResult && (state === "BUILD_FAILED" || state === "TIMED_OUT")) {
    return `This hand-in was built once more with the hidden tests. That build ${
      state === "TIMED_OUT" ? "took too long" : "failed"
    }, but the results of the other tests stay as they were.`;
  }
  return STATES[state].explanation;
}

/** Icon and word for the state of a build. */
export function BuildStateLabel({ state }: { state: State }) {
  const { label, tone, icon } = STATES[state];
  return (
    <span
      className={`inline-flex items-center gap-1 font-medium whitespace-nowrap ${tone}`}
    >
      <span className="inline-flex text-lg">{icon}</span>
      {label}
    </span>
  );
}

/** The same with the place in the queue or the step that runs. */
export function BuildState({ _build }: { _build: BuildStateFragment$key }) {
  const build = useFragment(
    graphql`
      fragment BuildStateFragment on BuildStatus {
        submissionId
        state
        phase
        queuePosition
      }
    `,
    _build,
  );
  const detail =
    build.state === "QUEUED" && build.queuePosition
      ? build.queuePosition === 1
        ? "next in line"
        : `number ${build.queuePosition} in line`
      : build.state === "RUNNING" && build.phase
        ? `step “${build.phase}”`
        : null;
  return (
    <span className="flex flex-wrap items-center gap-x-2">
      <BuildStateLabel state={build.state} />
      {detail && <span className="text-sm text-fg-muted">{detail}</span>}
    </span>
  );
}
