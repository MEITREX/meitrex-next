import mermaid from "mermaid";
import type { MarkdownRenderer } from "vitepress";

mermaid.initialize({ theme: "base", fontFamily: "Roboto, sans-serif", sequence: { actorMargin: 16, width: 110, diagramMarginX: 8 } });

let count = 0;

/**
 * Draws ```mermaid blocks while the site is built. The drawings take their colours from the variables in
 * theme/diagrams.css, so they follow the switch between light and dark, and readers load no code for them.
 */
export function mermaidDiagrams(md: MarkdownRenderer) {
  const fence = md.renderer.rules.fence!;
  md.renderer.rules.fence = (tokens, index, options, env, self) => {
    const token = tokens[index];
    if (token.info.trim() !== "mermaid") return fence(tokens, index, options, env, self);
    return `<div class="diagram" tabindex="0" v-pre><!--mermaid:${encodeURIComponent(token.content)}--></div>\n`;
  };

  // rules can't wait, but drawing takes a moment
  const render = md.renderAsync.bind(md);
  md.renderAsync = async (source, env) => {
    let html = await render(source, env);
    for (const [marker, code] of html.matchAll(/<!--mermaid:([^>]*?)-->/g)) {
      const drawing = await draw(decodeURIComponent(code));
      html = html.replace(marker, () => drawing);
    }
    return html;
  };
}

async function draw(code: string) {
  const { svg } = await mermaid.render(`diagram-${++count}`, code);
  // tells the style sheet how wide the drawing is by itself
  return svg.replace(/max-width:([\d.]+px)/, "$&;--diagram-width:$1");
}

/** For the search: the words in a drawing would only show up as a jumble. */
export const withoutDiagrams = (html: string) => html.replace(/<div class="diagram"[\s\S]*?<\/svg><\/div>/g, "");
