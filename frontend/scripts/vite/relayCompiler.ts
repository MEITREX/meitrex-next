import { execFile } from "node:child_process";
import { mkdirSync } from "node:fs";
import path from "node:path";
import { promisify } from "node:util";
import binary from "relay-compiler";
import type { Plugin } from "vite";

const run = promisify(execFile);

/**
 * Keeps __generated__ up to date in development: compiles at the start and when
 * a GraphQL document changes. "relay-compiler --watch" needs watchman.
 */
export function relayCompiler(): Plugin {
  const documents = new Map<string, string>();
  let last: Promise<unknown> = Promise.resolve();

  /** One run after the other, because each writes the same files. */
  function compile(cwd: string) {
    const next = last.then(() => run(binary, { cwd }));
    last = next.catch(() => {});
    return next.catch((error: { stdout?: string; message: string }) => {
      const output = error.stdout?.replace(/^\[INFO\].*\n/gm, "").trim();
      throw new Error(output || error.message);
    });
  }

  return {
    name: "meitrex:relay-compiler",
    apply: "serve",
    async configureServer({ config }) {
      // relay-compiler does not create the folder itself.
      mkdirSync(path.join(config.root, "__generated__"), { recursive: true });
      // The server also starts with an error, so that it can be corrected.
      await compile(config.root).catch((error: Error) =>
        config.logger.error(error.message),
      );
    },
    hotUpdate: {
      order: "pre",
      async handler({ type, file, read }) {
        if (this.environment.name !== "client") return;
        if (!/\.tsx?$/.test(file) || file.includes("/__generated__/")) return;
        const code = type === "delete" ? "" : await read();
        const found = (code.match(/\bgraphql`[^`]*`/g) ?? []).join("\n");
        if (found === (documents.get(file) ?? "")) return;
        // Vite shows the error in the browser if this fails.
        await compile(this.environment.config.root);
        documents.set(file, found);
      },
    },
  };
}
