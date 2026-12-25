import type {
  publicSettingsQuery,
  publicSettingsQuery$data,
} from "@/__generated__/publicSettingsQuery.graphql";
import { settingsQuery } from "@/src/publicSettings";
import { useMemo } from "react";
import { type Environment, fetchQuery, useLazyLoadQuery } from "react-relay";

export type LeaderboardPeriod = "WEEKLY" | "MONTHLY" | "ALL_TIME";

/**
 * Which kinds of gamification to show. Everything except `available` is
 * already false for users who have opted out.
 */
export type Features = {
  /** The administrators allow gamification at all, whatever the user chose. */
  available: boolean;
  /** Gamification is available and the user has not opted out. */
  gamification: boolean;
  /** Experience points and levels. */
  xp: boolean;
  achievements: boolean;
  quests: boolean;
  loginStreaks: boolean;
  /** Items, shop, inventory and coins. */
  items: boolean;
  lottery: boolean;
  leaderboards: boolean;
  playerTypes: boolean;
  /** Widgets and quests follow the player type of the user. */
  adaptive: boolean;
  tutorWidget: boolean;
  /** Health, fitness, growth, strength and power. */
  rewardScores: boolean;
  /** Comparison of the power scores in a course. */
  scoreboard: boolean;
  leaderboardPeriods: readonly LeaderboardPeriod[];
  lotteryPrice: number;
};

/** The switches among the features, for props such as `feature="items"`. */
export type FeatureName = {
  [Name in keyof Features]: Features[Name] extends boolean ? Name : never;
}[keyof Features];

/**
 * The gamification that administrators have switched on and the user wants.
 * Pass the course id on course pages, because courses can switch off more.
 * Suspends on the first call; later calls read the Relay store.
 */
export function useFeatures(courseId?: string): Features {
  const data = useLazyLoadQuery<publicSettingsQuery>(settingsQuery, {
    courseId,
  });
  return useMemo(() => toFeatures(data), [data]);
}

/** Loads the switches again, for example after an administrator changed one. */
export function refreshFeatures(environment: Environment, courseId?: string) {
  return fetchQuery<publicSettingsQuery>(
    environment,
    settingsQuery,
    { courseId },
    { networkCacheConfig: { force: true } },
  ).toPromise();
}

function toFeatures(data: publicSettingsQuery$data): Features {
  const settings = new Map<string, unknown>(
    data.publicSettings.map(({ key, value }) => [key, value]),
  );
  const choice = data.findUserSettings.gamification;

  const available = settings.get("gamification.enabled") === true;
  const gamification = available && choice !== "ALL_GAMIFICATION_DISABLED";
  const isOn = (key: string) => gamification && settings.get(key) === true;

  const items = isOn("gamification.items.enabled");
  const playerTypes = isOn("gamification.playerTypes.enabled");
  const rewardScores = isOn("reward.enabled");
  const periods = settings.get("gamification.leaderboards.periods");
  const leaderboardPeriods = Array.isArray(periods) ? periods : [];

  return {
    available,
    gamification,
    xp: isOn("gamification.xp.enabled"),
    achievements: isOn("gamification.achievements.enabled"),
    quests: isOn("gamification.quests.enabled"),
    loginStreaks: isOn("gamification.loginStreaks.enabled"),
    items,
    lottery: items && isOn("gamification.lottery.enabled"),
    leaderboards:
      isOn("gamification.leaderboards.enabled") &&
      leaderboardPeriods.length > 0,
    playerTypes,
    adaptive: playerTypes && choice === "ADAPTIVE_GAMIFICATION_ENABLED",
    tutorWidget: isOn("gamification.tutorWidget.enabled"),
    rewardScores,
    scoreboard: rewardScores && isOn("reward.scoreboard.enabled"),
    leaderboardPeriods,
    lotteryPrice: Number(settings.get("gamification.lottery.price") ?? 0),
  };
}
