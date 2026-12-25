import path from "node:path";
import type { Plugin } from "vite";

/**
 * Replaces graphql`…` by an import of the file that relay-compiler generated
 * for it, like Relay's Babel plugin, but without running Babel over the app.
 */
export function relay(): Plugin {
  let artifacts: string;

  return {
    name: "meitrex:relay",
    enforce: "pre",
    configResolved(config) {
      artifacts = path.join(config.root, "__generated__");
    },
    transform: {
      filter: {
        id: { include: /\.tsx?$/, exclude: /node_modules|__generated__/ },
        code: "graphql`",
      },
      handler(code, id) {
        const imports = new Set<string>();
        const result = code.replace(
          /\bgraphql`([^`]*)`/g,
          (document: string, text: string) => {
            const name = text.match(
              /^\s*(?:query|mutation|subscription|fragment)\s+(\w+)/m,
            )?.[1];
            if (!name) this.error(`GraphQL document without a name in ${id}`);
            imports.add(name);
            // The line breaks keep the line numbers for error messages.
            return `$relay_${name}${"\n".repeat(document.split("\n").length - 1)}`;
          },
        );
        // Imports are hoisted, so they can stand at the end.
        const lines = [...imports].map(
          (name) =>
            `import $relay_${name} from ${JSON.stringify(`${artifacts}/${name}.graphql`)};`,
        );
        return { code: `${result}\n${lines.join("\n")}`, map: null };
      },
    },
  };
}
