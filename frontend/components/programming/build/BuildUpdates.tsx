import type { BuildState } from "@/__generated__/BuildStateFragment.graphql";
import type { BuildUpdatesSubscription } from "@/__generated__/BuildUpdatesSubscription.graphql";
import type { SubmissionDetailsQuery } from "@/__generated__/SubmissionDetailsQuery.graphql";
import { onReconnect } from "@/src/RelayEnvironment";
import { useEffect, useMemo, useRef } from "react";
import {
  fetchQuery,
  graphql,
  useRelayEnvironment,
  useSubscription,
} from "react-relay";
import type {
  GraphQLSubscriptionConfig,
  RecordSourceSelectorProxy,
} from "relay-runtime";
import { SPREAD_MS } from "../useDates";
import { isOpen } from "./BuildState";
import { submissionDetailsQuery } from "./SubmissionDetails";

const MIN_REFRESH_MS = 5_000;

/**
 * Keeps builds on the page up to date. Shows nothing.
 *
 * The state of a build arrives through a subscription (for the whole exercise
 * see ExerciseBuildUpdates) and by asking now and then while a build is open.
 * `onChange` is called when more than that has to be loaded again: a new push,
 * a finished build, a lost connection, or the return from another window.
 */
export function BuildUpdates({
  participationId,
  openSubmissionIds,
  pollMs = 15_000,
  onChange,
}: {
  participationId?: string;
  openSubmissionIds: string[];
  pollMs?: number;
  onChange: () => void;
}) {
  const environment = useRelayEnvironment();
  const onChangeRef = useRef(onChange);
  useEffect(() => {
    onChangeRef.current = onChange;
  }, [onChange]);

  const openKey = openSubmissionIds.join(",");
  useEffect(() => {
    if (!openKey) return;
    const ids = openKey.split(",");
    const timer = setInterval(() => {
      for (const id of ids) {
        fetchQuery<SubmissionDetailsQuery>(
          environment,
          submissionDetailsQuery,
          { id },
          { networkCacheConfig: { force: true } },
        ).subscribe({ error: () => {} }); // the next round tries again
      }
    }, pollMs);
    return () => clearInterval(timer);
  }, [environment, openKey, pollMs]);

  // A finished build changes points, the submission that counts and more.
  const wasOpen = useRef(openSubmissionIds);
  useEffect(() => {
    const stillOpen = openKey.split(",");
    if (wasOpen.current.some((id) => !stillOpen.includes(id))) {
      onChangeRef.current();
    }
    wasOpen.current = openKey ? stillOpen : [];
  }, [openKey]);

  useEffect(() => onReconnect(() => onChangeRef.current()), []);

  useEffect(() => {
    let last = Date.now();
    function refresh() {
      if (document.visibilityState !== "visible") return;
      if (Date.now() - last < MIN_REFRESH_MS) return;
      last = Date.now();
      onChangeRef.current();
    }
    document.addEventListener("visibilitychange", refresh);
    window.addEventListener("focus", refresh);
    return () => {
      document.removeEventListener("visibilitychange", refresh);
      window.removeEventListener("focus", refresh);
    };
  }, []);

  return participationId ? (
    <Subscription
      participationId={participationId}
      onNewSubmission={() => onChangeRef.current()}
    />
  ) : null;
}

/** What the page knew of a build before a message about it. */
export type Known = "nothing" | "open" | "finished";

/** Puts the status from a subscription into its submission. */
export function copyStatus(
  store: RecordSourceSelectorProxy,
  field: string,
  submissionId: string | undefined,
): Known {
  const status = store.getRootField(field);
  const build =
    submissionId && store.get(submissionId)?.getLinkedRecord("build");
  if (!status || !build) return "nothing";
  const before = isOpen(build.getValue("state") as BuildState)
    ? "open"
    : "finished";
  build.copyFieldsFrom(status);
  return before;
}

function Subscription({
  participationId,
  onNewSubmission,
}: {
  participationId: string;
  onNewSubmission: () => void;
}) {
  const onNewRef = useRef(onNewSubmission);
  useEffect(() => {
    onNewRef.current = onNewSubmission;
  }, [onNewSubmission]);

  const known = useRef<Known>("open");
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined);
  useEffect(() => () => clearTimeout(timer.current), []);
  useSubscription(
    useMemo<GraphQLSubscriptionConfig<BuildUpdatesSubscription>>(
      () => ({
        subscription: graphql`
          subscription BuildUpdatesSubscription($participationId: UUID!) {
            programmingBuildStatus(participationId: $participationId) {
              submissionId
              state
              phase
              queuePosition
              queuedAt
              startedAt
              finishedAt
            }
          }
        `,
        variables: { participationId },
        updater: (store, data) => {
          known.current = copyStatus(
            store,
            "programmingBuildStatus",
            data?.programmingBuildStatus.submissionId,
          );
        },
        onNext: (data) => {
          if (known.current === "nothing") onNewRef.current();
          // A finished build that is reported again: the results were released.
          const state = data?.programmingBuildStatus.state;
          if (known.current === "finished" && state && !isOpen(state)) {
            clearTimeout(timer.current);
            timer.current = setTimeout(
              () => onNewRef.current(),
              Math.random() * SPREAD_MS,
            );
          }
        },
        onError: () => {}, // asking from time to time goes on
      }),
      [participationId],
    ),
  );
  return null;
}
