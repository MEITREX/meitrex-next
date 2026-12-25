import { WebStorageStateStore } from "oidc-client-ts";
import { SessionManager } from "./SessionManager";
import { getConfig, getOidcRedirectUrl } from "./config";

let manager: SessionManager | undefined;

/** Only one, because each has a timer that renews the tokens. */
export function getSessionManager() {
  const redirectUrl = getOidcRedirectUrl();
  return (manager ??= new SessionManager({
    authority: getConfig().oidcAuthority,
    client_id: getConfig().oidcClientId,
    redirect_uri: redirectUrl,
    silent_redirect_uri: new URL("/silent-sign-in.html", redirectUrl).href,
    // Somebody else may have signed in at the server in the meantime.
    validateSubOnSilentRenew: true,
    userStore: new WebStorageStateStore({ store: window.sessionStorage }),
  }));
}

const signOuts = new BroadcastChannel("meitrex-sign-out");

/** Tells the other tabs of this browser that the user signs out. */
export function announceSignOut() {
  signOuts.postMessage(null);
}

/** Calls the listener when the user signs out in another tab. */
export function onSignOutElsewhere(listener: () => void) {
  signOuts.addEventListener("message", listener);
  return () => signOuts.removeEventListener("message", listener);
}

/**
 * Forgets what the user has done in this tab. The tokens stay, because signing
 * out needs them and then removes them itself.
 */
export function clearTabStorage() {
  Object.keys(sessionStorage)
    .filter((key) => !key.startsWith("oidc."))
    .forEach((key) => sessionStorage.removeItem(key));
}
