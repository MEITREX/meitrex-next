/** What everybody may call a user: the nickname, or the user name without one. */
export function publicName(user: {
  readonly nickname: string;
  /** Null if there is a nickname. */
  readonly userName: string | null | undefined;
}) {
  return user.nickname || user.userName || "Unknown user";
}
