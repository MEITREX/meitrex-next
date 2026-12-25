import { useLevelInfoQuery } from "@/__generated__/useLevelInfoQuery.graphql";
import useBus from "@/src/bus";
import { usePathname } from "@/src/navigation";
import { useEffect, useState } from "react";
import { fetchQuery, graphql, useRelayEnvironment } from "react-relay";

/** Wait time for the server to do the level-up when the bar is full. */
const LEVEL_UP_RETRY_MS = 1_200;
const LEVEL_UP_RETRIES = 3;

type LevelInfo = {
  level: number;
  /** XP collected since the last level-up */
  xp: number;
  /** XP needed from the last level-up to the next */
  xpForLevel: number;
};

const query = graphql`
  query useLevelInfoQuery($userId: ID!) {
    getUser(userID: $userId) {
      requiredXP
      exceedingXP
      level
    }
  }
`;

// Kept across mounts, so that switching the layout does not blank the bar.
const lastKnown = new Map<string, LevelInfo>();

/**
 * Level and experience points. Loaded again on every new page and with every
 * notification, because those are the moments after something was completed.
 */
export function useLevelInfo(userId: string): LevelInfo | undefined {
  const environment = useRelayEnvironment();
  const pathname = usePathname();
  const [info, setInfo] = useState(() => lastKnown.get(userId));
  const [events, setEvents] = useState(0);
  useBus("notificationAdded", () => setEvents((old) => old + 1));

  useEffect(() => {
    let isStopped = false;
    let timer: ReturnType<typeof setTimeout>;

    async function load(retries: number) {
      try {
        const data = await fetchQuery<useLevelInfoQuery>(environment, query, {
          userId,
        }).toPromise();
        const user = data?.getUser?.[0];
        if (!user || isStopped) return;

        const xp = Math.max(0, Math.round(user.exceedingXP));
        const remaining = Math.max(0, Math.round(user.requiredXP));
        const next = { level: user.level, xp, xpForLevel: xp + remaining };
        lastKnown.set(userId, next);
        setInfo(next);
        if (remaining === 0 && retries > 0) {
          timer = setTimeout(() => load(retries - 1), LEVEL_UP_RETRY_MS);
        }
      } catch (error) {
        console.error("Loading the level failed", error);
      }
    }

    void load(LEVEL_UP_RETRIES);
    return () => {
      isStopped = true;
      clearTimeout(timer);
    };
  }, [environment, userId, pathname, events]);

  return info;
}
