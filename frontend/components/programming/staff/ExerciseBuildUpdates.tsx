import type { ExerciseBuildUpdatesQuery } from "@/__generated__/ExerciseBuildUpdatesQuery.graphql";
import type { ExerciseBuildUpdatesSubscription } from "@/__generated__/ExerciseBuildUpdatesSubscription.graphql";
import { useEffect, useMemo, useRef } from "react";
import {
  fetchQuery,
  graphql,
  useRelayEnvironment,
  useSubscription,
} from "react-relay";
import type { GraphQLSubscriptionConfig } from "relay-runtime";
import { isOpen } from "../build/BuildState";
import { copyStatus, type Known } from "../build/BuildUpdates";

/** Changes of this time are loaded together: a rebuild of all sends many. */
const COLLECT_MS = 2_000;
/** For more students than this, one request for everything is cheaper. */
const MAX_SINGLE_REQUESTS = 10;

/** What the table of students shows about one of them. */
const participationQuery = graphql`
  query ExerciseBuildUpdatesQuery($id: UUID!) {
    programmingParticipation(id: $id) {
      id
      dueDate
      submissionCount
      counted {
        id
        pushedAt
        build {
          submissionId
          state
        }
        result {
          buildFailed
          credits
          maxCredits
          unreleasedTests
          suspicions
        }
      }
      submissions(first: 1) {
        id
        build {
          submissionId
          state
          error
          ...BuildStateFragment
        }
      }
    }
  }
`;

/**
 * Keeps the builds of all students and of template and solution up to date.
 * Shows nothing.
 */
export function ExerciseBuildUpdates({
  assessmentId,
  participations,
  onChange,
}: {
  assessmentId: string;
  participations: readonly {
    readonly id: string;
    readonly repository: { readonly id: string };
  }[];
  /** Loads the exercise again. */
  onChange: () => void;
}) {
  const environment = useRelayEnvironment();
  const latest = useRef({ participations, onChange });
  useEffect(() => {
    latest.current = { participations, onChange };
  }, [participations, onChange]);

  const known = useRef<Known>("open");
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined);
  /** Ids of participations, or null if everything has to be loaded. */
  const waiting = useRef(new Set<string | null>());
  useEffect(() => () => clearTimeout(timer.current), []);

  useSubscription(
    useMemo<GraphQLSubscriptionConfig<ExerciseBuildUpdatesSubscription>>(() => {
      function load() {
        timer.current = undefined;
        const ids = [...waiting.current];
        waiting.current.clear();
        if (ids.includes(null) || ids.length > MAX_SINGLE_REQUESTS) {
          latest.current.onChange();
          return;
        }
        for (const id of ids) {
          fetchQuery<ExerciseBuildUpdatesQuery>(
            environment,
            participationQuery,
            { id: id! },
            { networkCacheConfig: { force: true } },
          ).subscribe({ error: () => {} }); // the next change tries again
        }
      }

      return {
        subscription: graphql`
          subscription ExerciseBuildUpdatesSubscription($assessmentId: UUID!) {
            programmingExerciseBuildStatus(assessmentId: $assessmentId) {
              submissionId
              repositoryId
              state
              phase
              queuePosition
              queuedAt
              startedAt
              finishedAt
              error
            }
          }
        `,
        variables: { assessmentId },
        updater: (store, data) => {
          known.current = copyStatus(
            store,
            "programmingExerciseBuildStatus",
            data?.programmingExerciseBuildStatus.submissionId,
          );
        },
        onNext: (data) => {
          if (!data) return;
          const { repositoryId, state } = data.programmingExerciseBuildStatus;
          // Waiting and running builds are complete with the status alone.
          if (known.current !== "nothing" && isOpen(state)) return;
          const participation = latest.current.participations.find(
            ({ repository }) => repository.id === repositoryId,
          );
          // A finished build that is reported again: the results were released.
          const isRelease = known.current === "finished" && !isOpen(state);
          waiting.current.add(isRelease ? null : (participation?.id ?? null));
          timer.current ??= setTimeout(load, COLLECT_MS);
        },
        onError: () => {}, // asking from time to time goes on
      };
    }, [environment, assessmentId]),
  );
  return null;
}
