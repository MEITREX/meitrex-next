import { existsSync, mkdirSync, readFileSync, rmSync, writeFileSync, readdirSync } from "node:fs";
import { dirname, join } from "node:path";
import type { Plugin } from "vite";
import { configurationPages } from "./configuration.ts";
import { eventPages } from "./events.ts";
import { graphqlPages } from "./graphql.ts";
import { repository } from "./sources.ts";
import { settingsPages } from "./settings.ts";

/** Address below docs/ and text of a page. */
export type Pages = Map<string, string>;

const docs = join(repository, "docs");

/**
 * Writes the pages of the reference from the sources of the platform, so that they can't get out of date. They are
 * ordinary pages for VitePress: found by the search, links into them are checked. Git ignores them.
 */
export function reference(): Plugin {
  write();
  return {
    name: "meitrex:reference",
    apply: "serve",
    configureServer({ watcher, config }) {
      const isSource = (file: string) => /\.(graphqls|kt)$|application\.yaml$|settings\.(json|py)$|README\.md$/.test(file);
      watcher.add(["backend", "services/docproc", "frontend/README.md"].map((path) => join(repository, path)));
      watcher.on("change", (file) => {
        if (!isSource(file)) return;
        try {
          write();
        } catch (error) {
          config.logger.error(String(error));
        }
      });
    },
  };
}

function write() {
  const pages: Pages = new Map([...graphqlPages(), ...eventPages(), ...settingsPages(), ...configurationPages()]);
  const folder = join(docs, "reference/graphql");
  if (existsSync(folder)) {
    for (const file of readdirSync(folder)) if (!pages.has(`reference/graphql/${file}`)) rmSync(join(folder, file));
  }
  for (const [name, text] of pages) {
    const file = join(docs, name);
    if (existsSync(file) && readFileSync(file, "utf8") === text) continue;
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, text);
  }
}
