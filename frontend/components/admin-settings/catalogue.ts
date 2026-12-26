import type { SettingsEditorQuery$data } from "@/__generated__/SettingsEditorQuery.graphql";
import { partition } from "lodash-es";

/**
 * How the settings pages arrange what the server offers. The structure follows
 * from the keys: `gamification.quests.enabled` switches everything that starts
 * with `gamification.quests.`. A new setting therefore shows up by itself; only
 * nicer titles are listed here.
 */

export type SettingValue = boolean | number | string | readonly string[];

export type Setting = Omit<
  SettingsEditorQuery$data["adminSettings"][number],
  "value" | "defaultValue" | "globalValue"
> & {
  value: SettingValue;
  defaultValue: SettingValue;
  /** For the whole installation, also if the course has its own value. */
  globalValue: SettingValue;
};

type SectionInfo = { prefix: string; title: string; description: string };

const SECTIONS: SectionInfo[] = [
  {
    prefix: "gamification.",
    title: "Gamification",
    description:
      "Experience points, achievements, quests, items and leaderboards",
  },
  {
    prefix: "ai.",
    title: "AI and tutor",
    description: "Which AI features exist, their models and limits",
  },
  {
    prefix: "programming.",
    title: "Programming exercises",
    description: "Exercises, browser IDE, limits for pushes and builds",
  },
  {
    prefix: "media.forum.",
    title: "Forum",
    description: "Course forum and anonymous posts",
  },
  {
    prefix: "quiz.",
    title: "Quizzes",
    description: "Correction and solutions",
  },
  {
    prefix: "flashcard.",
    title: "Flashcards",
    description: "Pauses between reviews",
  },
  {
    prefix: "assignment.",
    title: "UML exercises",
    description: "How solutions are graded",
  },
  {
    prefix: "content.",
    title: "Contents",
    description: "Order of the stages and repetition",
  },
  {
    prefix: "reward.",
    title: "Reward scores",
    description: "Scoreboard, health, fitness and power",
  },
  {
    prefix: "skilllevel.",
    title: "Skill levels",
    description: "When an answer raises a level",
  },
  {
    prefix: "media.",
    title: "Files",
    description: "Sizes, types and number of uploads",
  },
  {
    prefix: "course.",
    title: "Courses",
    description: "Joining, leaving and announcements",
  },
  {
    prefix: "notification.",
    title: "Notifications",
    description: "What users are notified about",
  },
  {
    prefix: "user.",
    title: "Users",
    description: "Deleting accounts, and what new users start with",
  },
];

const GROUP_TITLES: Record<string, string> = {
  "ai.limits.": "Limits",
  "ai.model.": "Models",
  "course.chapters.": "Chapters",
  "media.material.": "Course material",
  "media.submission.": "Files students hand in",
  "programming.builds.": "Builds",
  "programming.repositories.": "Pushes and repositories",
};

/** Whether the setting switches a feature on and off that users can see. */
export function isFeatureSwitch({ key, globalOffWins }: Setting) {
  return key.endsWith(".enabled") || globalOffWins;
}

export type SettingGroup = {
  id: string;
  title: string;
  /** Turns the group on and off. */
  toggle?: Setting;
  settings: Setting[];
};

export type SettingSection = {
  id: string;
  title: string;
  description?: string;
  /** Turns the whole section on and off. */
  toggle?: Setting;
  /** Settings outside of any group. */
  settings: Setting[];
  groups: SettingGroup[];
};

export function arrange(settings: readonly Setting[]): SettingSection[] {
  const byPrefix = new Map<string, Setting[]>();
  for (const setting of settings) {
    const prefix = sectionPrefix(setting);
    byPrefix.set(prefix, [...(byPrefix.get(prefix) ?? []), setting]);
  }

  const known = SECTIONS.map(({ prefix }) => prefix);
  const prefixes = [
    ...known.filter((prefix) => byPrefix.has(prefix)),
    ...[...byPrefix.keys()].filter((prefix) => !known.includes(prefix)),
  ];
  return prefixes.map((prefix) => toSection(prefix, byPrefix.get(prefix)!));
}

function sectionPrefix({ key, category }: Setting) {
  const matches = SECTIONS.map(({ prefix }) => prefix)
    .filter((prefix) => key.startsWith(prefix))
    .sort((a, b) => b.length - a.length);
  return matches[0] ?? `${category}.`;
}

function toSection(prefix: string, settings: Setting[]): SettingSection {
  const info = SECTIONS.find((section) => section.prefix === prefix);
  const toggle = settings.find(({ key }) => key === `${prefix}enabled`);

  const byGroup = new Map<string, Setting[]>();
  for (const setting of settings) {
    if (setting === toggle) continue;
    const [first, ...rest] = setting.key.slice(prefix.length).split(".");
    const group = rest.length > 0 ? first : "";
    byGroup.set(group, [...(byGroup.get(group) ?? []), setting]);
  }

  // A heading for a single setting would only repeat its label.
  const [single, grouped] = partition(
    [...byGroup],
    ([name, members]) => name === "" || members.length === 1,
  );

  return {
    id: prefix.slice(0, -1).replaceAll(".", "-"),
    title: info?.title ?? humanize(prefix.slice(0, -1)),
    description: info?.description,
    toggle,
    settings: single.flatMap(([, members]) => members),
    groups: grouped.map(([name, members]) => {
      const groupPrefix = `${prefix}${name}.`;
      const groupToggle = members.find(
        ({ key }) => key === `${groupPrefix}enabled`,
      );
      return {
        id: groupPrefix,
        title:
          groupToggle?.label ?? GROUP_TITLES[groupPrefix] ?? humanize(name),
        toggle: groupToggle,
        settings: members.filter((member) => member !== groupToggle),
      };
    }),
  };
}

export function allSettings(section: SettingSection): Setting[] {
  return [
    ...(section.toggle ? [section.toggle] : []),
    ...section.settings,
    ...section.groups.flatMap(groupSettings),
  ];
}

export function groupSettings({ toggle, settings }: SettingGroup): Setting[] {
  return toggle ? [toggle, ...settings] : settings;
}

/** The switch above this setting that is off, if any. */
export function switchedOffBy(setting: Setting, settings: readonly Setting[]) {
  const parts = setting.key.split(".");
  const switches = parts.map(
    (_, index) => `${parts.slice(0, index).join(".")}.enabled`,
  );
  return settings.find(
    ({ key, value }) =>
      value === false && key !== setting.key && switches.includes(key),
  );
}

export function isDefault({ value, defaultValue }: Setting) {
  return isSameValue(value, defaultValue);
}

export function isSameValue(a: SettingValue, b: SettingValue) {
  if (typeof a !== "object" || typeof b !== "object") return a === b;
  return a.length === b.length && a.every((entry) => b.includes(entry));
}

const numberFormat = new Intl.NumberFormat("en", { maximumFractionDigits: 6 });

export function formatNumber(value: number) {
  return numberFormat.format(value);
}

export function formatValue(
  { options, zeroMeansNoLimit }: Pick<Setting, "options" | "zeroMeansNoLimit">,
  value: SettingValue,
): string {
  if (typeof value === "boolean") return value ? "On" : "Off";
  if (typeof value === "number") {
    return value === 0 && zeroMeansNoLimit ? "no limit" : formatNumber(value);
  }
  if (typeof value === "string") {
    if (options.includes(value)) return humanize(value);
    const text = value.trim();
    if (!text) return "empty";
    return text.length > 60 ? `${text.slice(0, 60)}…` : text;
  }
  if (value.length === 0) return "none";
  if (value.length === options.length) return "all";
  return value.map(humanize).join(", ");
}

/** "ALL_TIME" and "tutorWidget" as a user would write them. */
export function humanize(name: string) {
  const words = name
    .replace(/([a-z])([A-Z])/g, "$1 $2")
    .replace(/[_.-]+/g, " ")
    .toLowerCase();
  return words.charAt(0).toUpperCase() + words.slice(1);
}
