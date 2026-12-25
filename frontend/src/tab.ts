/** Starts with "oidc." like the tokens, so signing out keeps it as well. */
const TAB_KEY = "oidc.tab";

/**
 * Duplicating a tab copies its storage, tokens included. If both used them, the
 * sign-in server would end the tokens of all tabs. So every tab holds a lock
 * with its name, and one that finds its name taken is a copy: it forgets the
 * tokens and signs in by itself.
 */
export async function claimTab() {
  // Browsers have locks only on https and localhost. Without them the first
  // renewal that is refused signs in again, see SessionManager.
  if (!navigator.locks) return;

  const name = sessionStorage.getItem(TAB_KEY);
  if (name && (await hold(name))) return;
  Object.keys(sessionStorage)
    .filter((key) => key.startsWith("oidc.user:"))
    .forEach((key) => sessionStorage.removeItem(key));
  const newName = crypto.randomUUID();
  sessionStorage.setItem(TAB_KEY, newName);
  await hold(newName);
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
