/**
 * Why somebody has been signed out. It outlasts the way to the sign-in page and
 * back, so that they read it there instead of being asked to sign in again.
 */
const KEY = "farewell";

export type Farewell =
  /** The user has deleted the account. */
  | "accountDeleted"
  /** The user has deleted the data, but the account is managed elsewhere. */
  | "dataDeleted"
  /** The server no longer knows the user. */
  | "deletedByOthers"
  /** The user has signed out in another tab. */
  | "signedOutElsewhere";

export function readFarewell() {
  return sessionStorage.getItem(KEY) as Farewell | null;
}

export function setFarewell(farewell: Farewell) {
  sessionStorage.setItem(KEY, farewell);
}

export function clearFarewell() {
  sessionStorage.removeItem(KEY);
}

let isDeletingOwn = false;

/**
 * Whether users are deleting their own account. The server refuses their other
 * requests before it has answered this one, and only its answer says what has
 * become of the account.
 */
export function isDeletingOwnAccount() {
  return isDeletingOwn;
}

export function setDeletingOwnAccount(isDeleting: boolean) {
  isDeletingOwn = isDeleting;
}
