import { useCallback, useEffect, useRef } from "react";
import { useAuth } from "react-oidc-context";
import type { GetToken } from "./RelayEnvironment";

/** Renew a little early, so the token is still valid when the server sees it. */
const MIN_VALID_SECONDS = 10;

/**
 * A function that always returns a valid access token. It never changes, so
 * renewing the token does not rerender anything that depends on it.
 */
export function useAccessToken(): GetToken {
  const auth = useAuth();
  const authRef = useRef(auth);

  useEffect(() => {
    authRef.current = auth;
  }, [auth]);

  return useCallback(async () => {
    const { user, signinSilent } = authRef.current;
    if (!user) return undefined;
    if ((user.expires_in ?? Infinity) > MIN_VALID_SECONDS) {
      return user.access_token;
    }
    // Without a user the session is over, and the server rejects the request.
    return (await signinSilent())?.access_token;
  }, []);
}
