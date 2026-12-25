const tabs = new Set([
  undefined,
  "chapters",
  "forum",
  "leaderboard",
  "members",
  "progress",
  "scoreboard",
  "settings",
  "skills",
  "statistics",
]);

/**
 * Whether an address below `/courses/<id>` is a tab of the course. The other
 * pages show one content and have a header of their own.
 */
export function isCoursePage(pathname: string) {
  const [, , , tab, item] = pathname.split("/");
  return tabs.has(tab) || (tab === "submissions" && !item);
}
