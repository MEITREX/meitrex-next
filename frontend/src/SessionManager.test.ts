import assert from "node:assert/strict";
import { beforeEach, mock, test } from "node:test";
import {
  ErrorResponse,
  InMemoryWebStorage,
  UserManager,
  WebStorageStateStore,
} from "oidc-client-ts";
import { SessionManager } from "./SessionManager.ts";

const store = new WebStorageStateStore({ store: new InMemoryWebStorage() });
const manager = new SessionManager({
  authority: "https://sign-in.example",
  client_id: "frontend",
  redirect_uri: "https://meitrex.example",
  automaticSilentRenew: false,
  userStore: store,
  stateStore: store,
});
const library = mock.method(UserManager.prototype, "signinSilent");
const refused = new ErrorResponse({ error: "invalid_grant" });

beforeEach(() => library.mock.resetCalls());

test("renewals at the same time use the refresh token once", async () => {
  library.mock.mockImplementation(async () => null);
  await Promise.all([manager.signinSilent(), manager.signinSilent()]);
  assert.equal(library.mock.callCount(), 1);
  await manager.signinSilent();
  assert.equal(library.mock.callCount(), 2);
});

test("a refused refresh token is replaced through the session at the server", async () => {
  library.mock.mockImplementation(async (args) => {
    if (!args?.forceIframeAuth) throw refused;
    return null;
  });
  assert.equal(await manager.signinSilent(), null);
  assert.equal(library.mock.callCount(), 2);
});

test("the session is over when the server refuses that as well", async () => {
  library.mock.mockImplementation(async (args) => {
    throw args?.forceIframeAuth ? new Error("login_required") : refused;
  });
  await assert.rejects(manager.signinSilent(), refused);
});

test("a lost connection is no reason to sign in again", async () => {
  library.mock.mockImplementation(async () => {
    throw new TypeError("Failed to fetch");
  });
  await assert.rejects(manager.signinSilent(), TypeError);
  assert.equal(library.mock.callCount(), 1);
});
