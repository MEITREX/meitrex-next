import { existsSync } from "node:fs";
import { dirname, relative, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import type { MarkdownRenderer } from "vitepress";

const root = fileURLToPath(new URL("../..", import.meta.url));
const docs = fileURLToPath(new URL("..", import.meta.url));

/**
 * Relative links to files outside docs/ work in the repository and in an editor; the site sends them to GitHub. A link to
 * a file that doesn't exist fails the build, as VitePress does it for pages.
 */
export const repositoryLinks = (address: string) => (md: MarkdownRenderer) => {
  md.core.ruler.push("repository-links", ({ tokens, env }) => {
    for (const token of tokens.flatMap((it) => it.children ?? [])) {
      const href = token.type === "link_open" ? token.attrGet("href") : null;
      if (!href?.startsWith("../") || !env.path) continue;
      const [path, anchor] = href.split("#");
      const file = resolve(dirname(env.path), decodeURI(path));
      if (file.startsWith(docs)) continue;
      const name = relative(root, file).replaceAll("\\", "/");
      if (!existsSync(file)) throw new Error(`${relative(root, env.path)} links to ${name}, which doesn't exist`);
      token.attrSet("href", `${address}/blob/main/${name}${anchor ? `#${anchor}` : ""}`);
    }
  });
};
