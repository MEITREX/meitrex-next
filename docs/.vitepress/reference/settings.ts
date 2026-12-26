import type { Pages } from "./index.ts";
import { code, escape, page, read } from "./sources.ts";

type Setting = {
  key: string;
  label: string;
  description: string;
  type: "BOOLEAN" | "INTEGER" | "DECIMAL" | "TEXT" | "CHOICE" | "MULTI_CHOICE";
  default: boolean | number | string | string[];
  options?: string[];
  minimum?: number;
  maximum?: number;
  /** 0 is possible too and switches the limit off. */
  zeroMeansNoLimit?: boolean;
  maxLength?: number;
  perCourse: boolean;
  courseValueBySuperUserOnly?: boolean;
  globalOffWins: boolean;
};

const titles: Record<string, string> = {
  ai: "AI",
  assignment: "UML exercises",
  content: "Learning paths",
  course: "Courses",
  flashcard: "Flashcards",
  gamification: "Gamification",
  media: "Files, forum and submissions",
  notification: "Notifications",
  programming: "Programming exercises",
  quiz: "Quizzes",
  reward: "Reward scores",
  skilllevel: "Skill levels",
  user: "Users",
};

/** docs/reference/settings.json is written and checked by SettingsReferenceTest in the backend. */
export function settingsPages(): Pages {
  const settings: Setting[] = JSON.parse(read("docs/reference/settings.json"));
  // the switch for a whole area first
  settings.sort((a, b) => Number(isMain(b)) - Number(isMain(a)));
  let text = page("Settings", "Everything administrators can change while the platform runs, with the value it has at first.", ["backend/modules"]);
  text += `
The application shows these settings on its administration page, and those marked *per course* also in each course. Four
sources are asked in this order: the value fixed by the installation, the value of the course, the value for the whole
platform, the default. To fix a value, see [Fixed settings](../operations/kubernetes.md#switches).
`;
  for (const category of [...new Set(settings.map((it) => it.key.split(".")[0]))].sort()) {
    if (!titles[category]) throw new Error(`settings.ts needs a title for the settings of "${category}"`);
    text += `\n## ${titles[category]}\n`;
    for (const setting of settings.filter((it) => it.key.startsWith(`${category}.`))) {
      text += `\n### ${escape(setting.label)} {#${anchor(setting.key)}}\n\n${code(setting.key)}\n\n`;
      if (setting.description) text += `${escape(setting.description)}\n\n`;
      text += facts(setting).map((fact) => `- ${fact}\n`).join("");
    }
  }
  return new Map([["reference/settings.md", text]]);
}

/** In lower case, because VitePress writes links to anchors that way. */
const anchor = (key: string) => key.replace(/[._]/g, "-").toLowerCase();

const isMain = ({ key }: Setting) => /^\w+\.enabled$/.test(key);

function facts(setting: Setting) {
  const { minimum, maximum } = setting;
  const range =
    maximum !== undefined ? `${number(minimum ?? 0)} to ${number(maximum)}` : minimum !== undefined ? `${number(minimum)} or more` : "";
  return [
    `Default: ${value(setting)}`,
    setting.options && `Possible: ${setting.options.map(code).join(", ")}`,
    range && `Possible: ${range}${setting.zeroMeansNoLimit ? ", or 0 for no limit" : ""}`,
    setting.maxLength && `At most ${number(setting.maxLength)} characters`,
    setting.perCourse &&
      (setting.globalOffWins
        ? "Per course: yes, but a course can't switch on what is off for the platform"
        : setting.courseValueBySuperUserOnly
          ? "Per course: yes, but only administrators of the platform can set it"
          : "Per course: yes"),
  ].filter((it) => !!it) as string[];
}

function value({ default: it, type }: Setting) {
  if (type === "BOOLEAN") return it ? "on" : "off";
  if (Array.isArray(it)) return it.length ? it.map(code).join(", ") : "none";
  if (typeof it === "number") return number(it);
  return it === "" ? "empty" : code(String(it));
}

const number = (it: number) => it.toLocaleString("en-GB", { maximumFractionDigits: 6 });
