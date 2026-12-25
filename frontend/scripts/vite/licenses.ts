import { existsSync, readdirSync, readFileSync, realpathSync } from "node:fs";
import path from "node:path";
import type { Plugin } from "vite";

const TEXTS = /^(licen[cs]e|copying|notice|copyright|third.?party.?notices)/i;

type Manifest = {
  name: string;
  version: string;
  license?: string;
  dependencies?: Record<string, string>;
};

/**
 * Writes the licences of all dependencies to /licenses.txt, because they ask to
 * be named wherever their code is given to somebody. It lists a few packages too
 * many: those that are installed but do not end up in the bundle.
 */
export function licenses(): Plugin {
  return {
    name: "meitrex:licenses",
    apply: "build",
    generateBundle() {
      const root = this.environment.config.root;
      const packages = new Map<string, string>();
      for (const name of dependenciesOf(root)) collect(name, root, packages);

      const sections = [...packages].sort(([a], [b]) => a.localeCompare(b));
      this.emitFile({
        type: "asset",
        fileName: "licenses.txt",
        source: [
          "MEITREX uses the following software.",
          ...sections.map(([title, text]) => `${title}\n\n${text}`),
        ].join(`\n\n${"=".repeat(78)}\n\n`),
      });
    },
  };
}

function dependenciesOf(folder: string) {
  return Object.keys(readManifest(folder).dependencies ?? {});
}

function readManifest(folder: string): Manifest {
  return JSON.parse(readFileSync(path.join(folder, "package.json"), "utf8"));
}

/** Adds a package that `parent` uses, and what it uses itself. */
function collect(name: string, parent: string, found: Map<string, string>) {
  const folder = find(name, parent);
  if (!folder) return;
  const { name: realName, version, license } = readManifest(folder);
  const title = `${realName} ${version} (${license ?? "see below"})`;
  if (found.has(title)) return;

  const texts = readdirSync(folder, { withFileTypes: true })
    .filter((entry) => entry.isFile() && TEXTS.test(entry.name))
    .map((entry) => readFileSync(path.join(folder, entry.name), "utf8").trim());
  found.set(title, texts.join("\n\n"));
  for (const next of dependenciesOf(folder)) collect(next, folder, found);
}

/** The way Node.js looks for packages: in each node_modules further up. */
function find(name: string, from: string): string | undefined {
  for (let folder = from; ; folder = path.dirname(folder)) {
    const candidate = path.join(folder, "node_modules", name);
    if (existsSync(path.join(candidate, "package.json")))
      return realpathSync(candidate);
    if (folder === path.dirname(folder)) return undefined;
  }
}
