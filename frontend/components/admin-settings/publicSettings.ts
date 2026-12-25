type PublicSettings = readonly {
  readonly key: string;
  readonly value: unknown;
}[];

/**
 * Reads a switch from the query field `publicSettings`. Also false if a switch
 * above it is off: "gamification.quests.enabled" needs "gamification.enabled".
 */
export function isSwitchedOn(settings: PublicSettings, key: string): boolean {
  const parts = key.split(".");
  const switches = parts
    .slice(1, -1)
    .map((_, index) => `${parts.slice(0, index + 1).join(".")}.enabled`);
  return [...switches, key].every(
    (name) => settings.find((setting) => setting.key === name)?.value !== false,
  );
}
