import { readFileSync } from "node:fs";
import { join, posix } from "node:path";
import { type SidebarSection, sidebar } from "./sidebar.ts";

/**
 * Fails the build for what VitePress doesn't look for: links to headings that don't exist, links of the sidebar to missing
 * pages, and pages that nobody can find in the sidebar.
 */
export function checkSite(files: string[], folder: string, base: string) {
  const html = new Map(files.map((file) => [address(file), readFileSync(join(folder, file.replace(/\.md$/, ".html")), "utf8")]));
  const linked = new Set(Object.values(sidebar).flatMap((section) => linksOf(section as SidebarSection)));
  const problems = [
    ...[...linked].filter((it) => !html.has(it)).map((it) => `The sidebar links to ${it}, which doesn't exist`),
    ...[...html.keys()].filter((it) => it !== "/" && !linked.has(it)).map((it) => `${it} is missing in the sidebar`),
  ];

  const anchors = new Map([...html].map(([page, text]) => [page, new Set([...text.matchAll(/ id="([^"]+)"/g)].map((it) => it[1]))]));
  for (const [page, text] of html) {
    for (const [, href] of text.matchAll(/<a [^>]*?href="([^"]+)"/g)) {
      const { origin, pathname, hash } = new URL(href, `http://docs${posix.join(base, page)}`);
      const target = `/${pathname.slice(base.length)}`;
      if (origin !== "http://docs" || !hash || !anchors.has(target)) continue;
      if (!anchors.get(target)!.has(decodeURIComponent(hash.slice(1)))) problems.push(`${page} links to ${target}${hash}, which doesn't exist`);
    }
  }
  if (problems.length) throw new Error(`${problems.length} problems:\n${[...new Set(problems)].join("\n")}`);
}

const address = (file: string) => `/${file.replace(/(^|\/)index\.md$/, "$1").replace(/\.md$/, "")}`;

const linksOf = (items: SidebarSection): string[] => items.flatMap((it) => [...(it.link ? [it.link] : []), ...linksOf(it.items ?? [])]);
