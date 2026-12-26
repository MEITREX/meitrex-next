import assert from "node:assert/strict";
import { beforeEach, test } from "node:test";
import { claimTab, rememberSignOut } from "./tab.ts";

const TOKENS = "oidc.user:https://sign-in.example:frontend";
const TOKEN = '{"session_state":"session 1"}';
const held = new Set<string>();

function asStorage(entries: Record<string, string>) {
  return Object.defineProperties(entries, {
    getItem: { value: (key: string) => entries[key] ?? null },
    setItem: { value: (key: string, value: string) => (entries[key] = value) },
    removeItem: { value: (key: string) => delete entries[key] },
  });
}

/** The part of a browser that claimTab needs, for one tab. */
function openTab(storage: Record<string, string>) {
  asStorage(storage);
  const request = async (
    name: string,
    _options: unknown,
    callback: (lock: object | null) => unknown,
  ) => {
    if (held.has(name)) return callback(null);
    held.add(name);
    return callback({ name });
  };
  Object.defineProperty(globalThis, "navigator", {
    value: { locks: { request } },
    configurable: true,
  });
  Object.assign(globalThis, { sessionStorage: storage });
  return claimTab();
}

beforeEach(() => {
  held.clear();
  Object.assign(globalThis, { localStorage: asStorage({}) });
});

test("a copy of a tab gets a name of its own and forgets the tokens", async () => {
  const original: Record<string, string> = {};
  await openTab(original);
  original[TOKENS] = TOKEN;
  const copy = { ...original };
  await openTab(copy);
  assert.equal(copy[TOKENS], undefined);
  assert.notEqual(copy["oidc.tab"], original["oidc.tab"]);
  assert.equal(original[TOKENS], TOKEN);
});

test("a tab keeps its tokens when it is loaded again", async () => {
  const storage: Record<string, string> = {};
  await openTab(storage);
  storage[TOKENS] = TOKEN;
  held.clear(); // the browser does it when the page is gone
  await openTab({ ...storage });
  assert.equal(sessionStorage[TOKENS], TOKEN);
});

test("a tab that comes back after signing out has no tokens", async () => {
  const storage: Record<string, string> = {};
  await openTab(storage);
  storage[TOKENS] = TOKEN;
  held.clear(); // the tab is closed, or shows another site

  rememberSignOut("another session");
  await openTab({ ...storage });
  assert.equal(sessionStorage[TOKENS], TOKEN);
  held.clear();

  rememberSignOut("session 1");
  await openTab({ ...storage });
  assert.equal(sessionStorage[TOKENS], undefined);
});
