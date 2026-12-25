export type KotlinParameter = { name: string; type: string; default?: string; doc: string };
export type KotlinClass = { name: string; doc: string; parameters: KotlinParameter[]; body: string; start: number; end: number };

/**
 * The classes in a piece of Kotlin with the parameters of their constructors and the comments above both. Knows as much
 * of the language as data classes for events and properties need.
 */
export function classesIn(source: string): KotlinClass[] {
  const classes: KotlinClass[] = [];
  for (const match of source.matchAll(/^[ \t]*(?:data )?class (\w+)\(/gm)) {
    const open = match.index + match[0].length - 1;
    const close = closing(source, open);
    const rest = /^[^\n{]*\{/.exec(source.slice(close + 1));
    const bodyStart = rest ? close + 1 + rest[0].length - 1 : -1;
    classes.push({
      name: match[1],
      doc: docBefore(source.slice(0, match.index)),
      parameters: split(source.slice(open + 1, close)).flatMap(parameter),
      body: rest ? source.slice(bodyStart + 1, closing(source, bodyStart)) : "",
      start: match.index,
      end: close + 1,
    });
  }
  return classes;
}

/** The words of the KDoc comment that ends the text, without its stars; annotations may stand between. */
export function docBefore(text: string): string {
  const match = /\/\*\*((?:(?!\*\/)[\s\S])*)\*\/\s*(?:@[\w.]+(?:\([^\n]*\))?\s*)*$/.exec(text);
  return match ? words(match[1]) : "";
}

function words(comment: string) {
  return comment
    .replace(/^[ \t]*\*[ \t]?/gm, "")
    .replace(/\[(?:[\w.]+\.)?(\w+)\]/g, "`$1`")
    .replace(/\s+/g, " ")
    .trim();
}

function parameter(text: string): KotlinParameter[] {
  const comments = [...text.matchAll(/\/\*\*([\s\S]*?)\*\//g)].map((match) => words(match[1])).join(" ");
  const plain = text.replace(/\/\*[\s\S]*?\*\//g, "").replace(/^\s*\/\/.*$/gm, "").trim();
  const match = /^(?:@\S+\s+)*(?:private |override )*(?:val |var )?(\w+):\s*([\s\S]+)$/.exec(plain);
  if (!match) return [];
  const [type, ...value] = match[2].split(/ = /);
  return [{ name: match[1], type: type.trim(), default: value.length ? value.join(" = ").trim() : undefined, doc: comments }];
}

/** Position of the bracket that closes the one at `open`; brackets in strings and comments don't count. */
function closing(source: string, open: number): number {
  let depth = 0;
  for (const { char, index } of code(source, open)) {
    if ("([{<".includes(char) && !(char === "<" && !/\w/.test(source[index - 1]))) depth++;
    if (")]}>".includes(char) && !(char === ">" && source[index - 1] === "-")) depth--;
    if (depth === 0) return index;
  }
  throw new Error("Bracket without an end in: " + source.slice(open, open + 80));
}

/** Splits at the commas between parameters. */
function split(source: string): string[] {
  const parts: string[] = [];
  let depth = 0;
  let start = 0;
  for (const { char, index } of code(source, 0)) {
    if ("([{<".includes(char)) depth++;
    else if (")]}".includes(char) || (char === ">" && source[index - 1] !== "-")) depth--;
    else if (char === "," && depth === 0) {
      parts.push(source.slice(start, index));
      start = index + 1;
    }
  }
  return [...parts, source.slice(start)].filter((part) => part.trim());
}

function* code(source: string, from: number) {
  const skip = /"""[\s\S]*?"""|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\])'|\/\*[\s\S]*?\*\/|\/\/[^\n]*/y;
  for (let index = from; index < source.length; index++) {
    skip.lastIndex = index;
    const skipped = skip.exec(source);
    if (skipped) index += skipped[0].length - 1;
    else yield { char: source[index], index };
  }
}
