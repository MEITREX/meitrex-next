import {
  ErrorResponse,
  type SigninSilentArgs,
  UserManager,
} from "oidc-client-ts";

/**
 * The tokens of this tab. Every tab signs in by itself, through the session at
 * the sign-in server, so that no two tabs use the same refresh token: the
 * server accepts each one only once.
 */
export class SessionManager extends UserManager {
  private renewal?: ReturnType<UserManager["signinSilent"]>;

  /** The timer and requests that need a valid token share one renewal. */
  override signinSilent(args?: SigninSilentArgs) {
    this.renewal ??= this.renew(args).finally(() => {
      this.renewal = undefined;
    });
    return this.renewal;
  }

  private async renew(args?: SigninSilentArgs) {
    try {
      return await super.signinSilent(args);
    } catch (error) {
      if (!(error instanceof ErrorResponse)) throw error;
      // The refresh token was used before, for example because the answer got
      // lost. The session at the server may well go on, and the page stays.
      return super
        .signinSilent({ ...args, forceIframeAuth: true })
        .catch(() => Promise.reject(error));
    }
  }
}
