// Checks the text contrast of the design tokens in styles/tokens.css
// (WCAG AA: 4.5:1 for text, 3:1 for control outlines and focus rings).
import fs from "node:fs";

const css = fs.readFileSync(
  new URL("../styles/tokens.css", import.meta.url),
  "utf8",
);

const blocks = {
  light: css.match(/^:root \{([\s\S]*?)^\}/m)[1],
  dark: css.match(/^\[data-theme="dark"\] \{([\s\S]*?)^\}/m)[1],
};

const semantic = [
  "primary",
  "secondary",
  "success",
  "warning",
  "error",
  "info",
];
const contentTypes = ["media", "quiz", "assignment", "flashcards"];

/** [foreground, backgrounds, minimum ratio] */
const pairs = [
  ["fg", ["canvas", "surface", "surface-muted"], 4.5],
  ["fg-muted", ["canvas", "surface", "surface-muted"], 4.5],
  ["fg-subtle", ["canvas", "surface", "surface-muted"], 4.5],
  ["fg-faint", ["canvas", "surface", "surface-muted"], 4.5],
  ["brand", ["canvas", "surface"], 4.5],
  ["nav-active", ["surface", "nav-active-bg"], 4.5],
  ["line-control", ["surface", "surface-muted"], 3],
  ["focus", ["canvas", "surface", "surface-muted"], 3],
  ...semantic.flatMap((name) => [
    [name, ["surface", "surface-muted", `${name}-soft`], 4.5],
    [`on-${name}`, [name, `${name}-dark`], 4.5],
    [`${name}-light`, ["surface"], 3],
    ["fg", [`${name}-soft`], 4.5],
  ]),
  ...contentTypes.map((name) => [name, [`${name}-soft`, "surface"], 4.5]),
];

function luminance(hex) {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const channel = parseInt(hex.slice(i, i + 2), 16) / 255;
    return channel <= 0.04045
      ? channel / 12.92
      : ((channel + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

let failed = 0;
for (const [mode, block] of Object.entries(blocks)) {
  const tokens = Object.fromEntries(
    [...block.matchAll(/--mx-([\w-]+):\s*(#[0-9a-f]{6})/g)].map((m) => [
      m[1],
      m[2],
    ]),
  );
  for (const [foreground, backgrounds, minimum] of pairs) {
    for (const background of backgrounds) {
      const [a, b] = [foreground, background].map((name) => {
        if (!tokens[name]) throw new Error(`${mode}: no colour --mx-${name}`);
        return luminance(tokens[name]);
      });
      const ratio = (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
      if (ratio < minimum) {
        failed++;
        console.error(
          `${mode}: ${foreground} on ${background} is ${ratio.toFixed(2)}:1, needs ${minimum}:1`,
        );
      }
    }
  }
}

if (failed) process.exit(1);
console.log("All token pairs have enough contrast.");
