import assert from "node:assert/strict";
import { test } from "node:test";
import { toAppPath } from "./address.ts";

const location = new URL("https://meitrex.example/courses/1/forum?page=2");
Object.assign(globalThis, { window: { location } });

test("addresses of the app become paths", () => {
  for (const [href, path] of [
    ["/courses/1?tab=a#b", "/courses/1?tab=a#b"],
    ["../2", "/courses/2"],
    ["?page=3", "/courses/1/forum?page=3"],
    ["https://meitrex.example/profile", "/profile"],
  ])
    assert.equal(toAppPath(href), path);
});

test("other sites are not part of the app", () => {
  for (const href of [
    "https://other.example/x",
    "http://meitrex.example/x",
    "https://meitrex.example.other.example/x",
    "https://meitrex.example@other.example/x",
    "//other.example/x",
    "///other.example/x",
    "/\\other.example/x",
    "\\\\other.example/x",
    "/\t/other.example/x",
    " //other.example/x",
    "javascript:alert(1)",
    "data:text/html,x",
    "blob:https://meitrex.example/1",
    "mailto:a@other.example",
    "//",
  ])
    assert.equal(toAppPath(href), undefined, href);
});

test("a path never starts like the address of another site", () => {
  for (const href of [
    "https://meitrex.example//other.example/x",
    "https://meitrex.example/\\other.example/x",
    "/.//other.example/x",
    "/a/..//other.example/x",
  ])
    assert.equal(toAppPath(href), "/other.example/x", href);
});
