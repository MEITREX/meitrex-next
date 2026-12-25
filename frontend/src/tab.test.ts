import assert from "node:assert/strict";
import { afterEach, test } from "node:test";
import { claimTab } from "./tab.ts";

const TOKENS = "oidc.user:https://sign-in.example:frontend";
const held = new Set<string>();

/** The part of a browser that claimTab needs, for one tab. */
function openTab(storage: Record<string, string>) {
  Object.defineProperties(storage, {
    getItem: { value: (key: string) => storage[key] ?? null },
    setItem: { value: (key: string, value: string) => (storage[key] = value) },
    removeItem: { value: (key: string) => delete storage[key] },
  });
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

afterEach(() => held.clear());

test("a copy of a tab gets a name of its own and forgets the tokens", async () => {
  const original: Record<string, string> = {};
  await openTab(original);
  original[TOKENS] = "tokens";
  const copy = { ...original };
  await openTab(copy);
  assert.equal(copy[TOKENS], undefined);
  assert.notEqual(copy["oidc.tab"], original["oidc.tab"]);
  assert.equal(original[TOKENS], "tokens");
});

test("a tab keeps its tokens when it is loaded again", async () => {
  const storage: Record<string, string> = {};
  await openTab(storage);
  storage[TOKENS] = "tokens";
  held.clear(); // the browser does it when the page is gone
  await openTab({ ...storage });
  assert.equal(sessionStorage[TOKENS], "tokens");
});
