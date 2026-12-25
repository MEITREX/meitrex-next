import caladea400 from "@fontsource/caladea/400.css?inline";
import caladea400Italic from "@fontsource/caladea/400-italic.css?inline";
import caladea700 from "@fontsource/caladea/700.css?inline";
import caladea700Italic from "@fontsource/caladea/700-italic.css?inline";
import carlito400 from "@fontsource/carlito/400.css?inline";
import carlito400Italic from "@fontsource/carlito/400-italic.css?inline";
import carlito700 from "@fontsource/carlito/700.css?inline";
import carlito700Italic from "@fontsource/carlito/700-italic.css?inline";

export const caladea = () =>
  prepare(caladea400 + caladea400Italic + caladea700 + caladea700Italic);

/** Many files use Calibri for the text and Calibri Light for the headings. */
export function carlito() {
  const styles = prepare(
    carlito400 + carlito400Italic + carlito700 + carlito700Italic,
  );
  const light = styles
    .replace(/font-family:\s*(['"]?)Carlito\1/g, 'font-family:"Calibri Light"')
    .replace(/src:\s*/g, 'src:local("Calibri Light"),');
  return styles + light;
}

/**
 * For Word files the library loads every rule it is given, whatever the text
 * needs. So only Latin and Greek stay; other scripts get a font of the system.
 */
const LEFT_OUT = /-(cyrillic|cyrillic-ext|greek-ext|vietnamese)-\d/;

function prepare(styles: string) {
  const rules = styles.match(/@font-face\s*\{[^}]*\}/g) ?? [];
  return rules
    .filter((rule) => !LEFT_OUT.test(rule))
    .map(absolute)
    .join("\n");
}

/** The library would take the addresses as relative to Google's. */
function absolute(rule: string) {
  return rule.replace(
    /url\((['"]?)([^'")]+)\1\)/g,
    (_, _quote, url: string) => `url("${new URL(url, document.baseURI).href}")`,
  );
}
