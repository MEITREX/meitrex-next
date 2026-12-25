import type { DefaultTheme } from "vitepress";
import { concepts } from "./sidebar/concepts.ts";
import { decisions } from "./sidebar/decisions.ts";
import { design } from "./sidebar/design.ts";
import { development } from "./sidebar/development.ts";
import { guide } from "./sidebar/guide.ts";
import { operations } from "./sidebar/operations.ts";
import { reference } from "./sidebar/reference.ts";

export type SidebarSection = DefaultTheme.SidebarItem[];

/** Which pages the left column shows, by the folder one is in. Each section has its own file in sidebar/. */
export const sidebar: DefaultTheme.SidebarMulti = {
  "/guide/": guide,
  "/concepts/": concepts,
  "/operations/": operations,
  "/development/": [...development, ...design],
  "/design/": [...development, ...design],
  "/reference/": reference,
  "/decisions/": decisions,
};
