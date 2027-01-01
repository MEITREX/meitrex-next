import { globSync, readFileSync } from "node:fs";
import { join, relative } from "node:path";
import { fileURLToPath } from "node:url";

export const repository = fileURLToPath(new URL("../../..", import.meta.url));

export const read = (path: string) => readFileSync(join(repository, path), "utf8");

/** Paths from the root of the repository, in a stable order. */
export const find = (pattern: string) =>
  globSync(join(repository, pattern))
    .map((path) => relative(repository, path).replaceAll("\\", "/"))
    .sort();

/** The start of a generated page: "Edit this page" would lead nowhere. */
export function page(title: string, description: string, sources: string[]) {
  const links = sources.map((path) => `[\`${path.endsWith(".kt") ? path.split("/").at(-1) : path}\`](https://github.com/MEITREX/meitrex-next/tree/main/${path})`);
  return `---
title: ${title}
description: ${JSON.stringify(description.replace(/\[([^\]]*)\]\([^)]*\)/g, "$1"))}
editLink: false
lastUpdated: false
---

# ${title}

${description}

*Generated from ${new Intl.ListFormat("en-GB").format(links)}. To correct something, change it there.*
`;
}

/** Text of the sources in a page: nothing in it is HTML or a Vue expression. Keeps \`code\` as it is. */
export function escape(text: string) {
  return text
    .split(/(`[^`]*`)/)
    .map((part, i) => (i % 2 ? part : part.replace(/[<>*_[\]{}|]/g, (c) => `&#${c.charCodeAt(0)};`)))
    .join("");
}

/** The same for a table cell. */
export const cell = (text: string) =>
  escape(text.replace(/\s*\n\s*/g, " ").trim()).replace(/`[^`]*\|[^`]*`/g, (code) => code.replaceAll("|", "\\|"));

/** Leaves out columns in which nothing stands. */
export function table(head: string[], rows: string[][]) {
  const used = head.map((_, i) => rows.some((row) => row[i]));
  const line = (row: string[]) => `| ${row.filter((_, i) => used[i]).join(" | ")} |`;
  return [head, head.map(() => "---"), ...rows].map(line).join("\n");
}

export const code = (text: string) => `\`${text}\``;
