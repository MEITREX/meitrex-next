import { fileURLToPath } from "node:url";
import { defineConfig } from "vitepress";
import { checkSite } from "./checkSite.ts";
import { mermaidDiagrams, withoutDiagrams } from "./mermaid.ts";
import { reference } from "./reference/index.ts";
import { repositoryLinks } from "./repositoryLinks.ts";
import { sidebar } from "./sidebar.ts";

const repository = "https://github.com/MEITREX/meitrex-next";
// "/repository/" on GitHub Pages, "/" on a domain of its own
const base = process.env.DOCS_BASE ?? "/";

export default defineConfig({
  title: "MEITREX",
  titleTemplate: ":title | MEITREX documentation",
  description: "Documentation of the learning platform MEITREX: for students, lecturers, administrators and developers",
  lang: "en-GB",
  base,
  cleanUrls: true,
  lastUpdated: true,
  // addresses of a system on the reader's own computer
  ignoreDeadLinks: [/^https?:\/\/localhost/],
  buildEnd: ({ pages, outDir }) => checkSite(pages, outDir, base),
  head: [["link", { rel: "icon", href: `${base}logo.svg`, type: "image/svg+xml" }]],
  markdown: {
    config(md) {
      mermaidDiagrams(md);
      repositoryLinks(repository)(md);
    },
    theme: { light: "github-light-high-contrast", dark: "github-dark" },
  },
  vite: {
    plugins: [reference(), darkClass()],
    // styles/tokens.css of the frontend and the sources of the reference lie outside this folder
    server: { fs: { allow: [fileURLToPath(new URL("../..", import.meta.url))] } },
  },
  themeConfig: {
    logo: { src: "/logo.svg", alt: "" },
    nav: [
      { text: "Guide", link: "/guide/", activeMatch: "^/guide/" },
      { text: "Concepts", link: "/concepts/", activeMatch: "^/concepts/" },
      { text: "Operations", link: "/operations/", activeMatch: "^/operations/" },
      { text: "Development", link: "/development/", activeMatch: "^/(development|design|decisions)/" },
      { text: "Reference", link: "/reference/", activeMatch: "^/reference/" },
    ],
    sidebar,
    outline: { level: [2, 3], label: "On this page" },
    search: {
      provider: "local",
      options: {
        async _render(source, env, md) {
          const html = await md.renderAsync(source, env);
          return env.frontmatter?.search === false ? "" : withoutDiagrams(html);
        },
      },
    },
    socialLinks: [{ icon: "github", link: repository, ariaLabel: "Source code on GitHub" }],
    editLink: { pattern: `${repository}/edit/main/docs/:path`, text: "Edit this page" },
    lastUpdated: { text: "Last updated", formatOptions: { dateStyle: "medium" } },
    notFound: {
      title: "Page not found",
      quote: "This page doesn't exist or has moved. The search at the top finds pages by their words.",
      linkText: "To the start page",
    },
  },
});

/** The application marks dark mode with an attribute, VitePress with a class. */
function darkClass() {
  return {
    name: "meitrex:dark-class",
    enforce: "pre" as const,
    transform(code: string, id: string) {
      if (/\/styles\/tokens\.css(\?|$)/.test(id)) return code.replaceAll('[data-theme="dark"]', ".dark");
    },
  };
}
