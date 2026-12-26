/** Starts with "oidc." like the tokens, so signing out keeps it as well. */
const TAB_KEY = "oidc.tab";

/** Sessions at the sign-in server that were ended in this browser. */
const ENDED_KEY = "meitrex-ended-sessions";

/**
 * Duplicating a tab copies its storage, tokens included. If both used them, the
 * sign-in server would end the tokens of all tabs. So every tab holds a lock
 * with its name, and one that finds its name taken is a copy: it forgets the
 * tokens and signs in by itself.
 */
export async function claimTab() {
  if (hasSignedOut()) forgetTokens();

  // Browsers have locks only on https and localhost. Without them the first
  // renewal that is refused signs in again, see SessionManager.
  if (!navigator.locks) return;

  const name = sessionStorage.getItem(TAB_KEY);
  if (name && (await hold(name))) return;
  forgetTokens();
  const newName = crypto.randomUUID();
  sessionStorage.setItem(TAB_KEY, newName);
  await hold(newName);
}

/**
 * "Back" and "Reopen closed tab" also bring back the tokens of a tab that was
 * not there when the user signed out in another one, and the server accepts
 * them for some more minutes. So the sessions that are over are written down.
 */
export function rememberSignOut(session: string | null | undefined) {
  if (!session) return;
  const ended = [...endedSessions(), session].slice(-20);
  localStorage.setItem(ENDED_KEY, JSON.stringify(ended));
}

/** Whether the tokens in this tab are from before signing out elsewhere. */
export function hasSignedOut() {
  const ended = endedSessions();
  return tokenKeys().some((key) =>
    ended.includes(JSON.parse(sessionStorage.getItem(key)!).session_state),
  );
}

function endedSessions(): string[] {
  return JSON.parse(localStorage.getItem(ENDED_KEY) ?? "[]");
}

const tokenKeys = () =>
  Object.keys(sessionStorage).filter((key) => key.startsWith("oidc.user:"));

function forgetTokens() {
  tokenKeys().forEach((key) => sessionStorage.removeItem(key));
}

/** Holds the lock until the page is closed. False if another tab has it. */
function hold(name: string) {
  return new Promise<boolean>((resolve, reject) => {
    navigator.locks
      .request(`meitrex-tab-${name}`, { ifAvailable: true }, (lock) => {
        resolve(lock !== null);
        return lock ? new Promise<void>(() => {}) : undefined;
      })
      .catch(reject);
  });
}
