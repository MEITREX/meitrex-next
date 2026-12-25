import type { Plugin } from "vite";

/**
 * The @codingame/monaco-vscode-* packages expect the text of a stylesheet from
 * an import and attach it to the page themselves.
 */
export function codingameCss(): Plugin {
  return {
    name: "meitrex:codingame-css",
    enforce: "pre",
    resolveId: {
      filter: { id: /\.css$/ },
      async handler(source, importer, options) {
        const resolved = await this.resolve(source, importer, options);
        return resolved?.id.match(/\/@codingame\/monaco-vscode.*\.css$/)
          ? { ...resolved, id: `${resolved.id}?inline` }
          : undefined;
      },
    },
  };
}
