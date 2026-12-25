/**
 * Parser for the part of Markdown that problem statements use: headings,
 * paragraphs, lists, tasks, quotes, code, tables, links and images. It knows no
 * HTML. The result is data; Markdown.tsx turns it into elements.
 */

export type Block =
  | { type: "heading"; level: number; text: string }
  | { type: "paragraph"; text: string }
  | { type: "code"; text: string }
  | { type: "quote"; blocks: Block[] }
  | { type: "list"; ordered: boolean; start: number; items: ListItem[] }
  | { type: "table"; header: string[]; rows: string[][] }
  | { type: "rule" };

/** `checked` is null for items without a box. */
type ListItem = { checked: boolean | null; blocks: Block[] };

export type Inline =
  | string
  | { type: "code"; text: string }
  | { type: "strong" | "emphasis" | "deleted"; children: Inline[] }
  | { type: "link"; href: string; children: Inline[] }
  | { type: "image"; src: string; alt: string }
  | { type: "break" };

const MAX_DEPTH = 8;

const FENCE = /^ {0,3}(`{3,}|~{3,})[^`]*$/;
const HEADING = /^ {0,3}(#{1,6})(?:[ \t]+(.*?))?(?:[ \t]+#+)?[ \t]*$/;
const RULE = /^ {0,3}([-*_])(?:[ \t]*\1){2,}[ \t]*$/;
const QUOTE = /^ {0,3}> ?/;
const LIST_ITEM = /^( *)([-*+]|(\d{1,9})[.)])( +|$)/;
const TABLE_LINE =
  /^ {0,3}\|?[ \t]*:?-+:?[ \t]*(\|[ \t]*:?-+:?[ \t]*)*\|?[ \t]*$/;
const TASK = /^\[([ xX])\] +/;

export function parseBlocks(source: string): Block[] {
  return parseLines(
    source.replace(/\r\n?/g, "\n").replaceAll("\t", "    ").split("\n"),
    0,
  );
}

function parseLines(lines: string[], depth: number): Block[] {
  const blocks: Block[] = [];
  let i = 0;

  /** Takes lines as long as the condition holds. */
  function takeWhile(condition: (line: string, index: number) => boolean) {
    const from = i;
    while (i < lines.length && condition(lines[i], i)) i++;
    return lines.slice(from, i);
  }

  while (i < lines.length) {
    const line = lines[i];
    if (!line.trim()) {
      i++;
      continue;
    }

    const fence = FENCE.exec(line)?.[1];
    if (fence) {
      i++;
      const text = takeWhile((next) => !closes(fence, next));
      i++; // the closing line
      blocks.push({ type: "code", text: text.join("\n") });
      continue;
    }

    const heading = HEADING.exec(line);
    if (heading) {
      i++;
      blocks.push({
        type: "heading",
        level: heading[1].length,
        text: heading[2] ?? "",
      });
      continue;
    }

    if (RULE.test(line)) {
      i++;
      blocks.push({ type: "rule" });
      continue;
    }

    if (depth < MAX_DEPTH && QUOTE.test(line)) {
      const quoted = takeWhile((next) => QUOTE.test(next));
      blocks.push({
        type: "quote",
        blocks: parseLines(
          quoted.map((next) => next.replace(QUOTE, "")),
          depth + 1,
        ),
      });
      continue;
    }

    if (depth < MAX_DEPTH && LIST_ITEM.test(line)) {
      blocks.push(parseList());
      continue;
    }

    if (line.startsWith("    ")) {
      const code = takeWhile((next) => next.startsWith("    ") || !next.trim());
      blocks.push({
        type: "code",
        text: code
          .map((next) => next.slice(4))
          .join("\n")
          .trimEnd(),
      });
      continue;
    }

    if (isTable(i)) {
      const header = cells(line);
      i += 2;
      const rows = takeWhile((next) => next.includes("|"));
      blocks.push({ type: "table", header, rows: rows.map(cells) });
      continue;
    }

    const start = i;
    const text = takeWhile(
      (next, index) =>
        index === start || (!!next.trim() && !startsBlock(index)),
    );
    blocks.push({ type: "paragraph", text: text.join("\n").trim() });
  }

  function isTable(index: number) {
    return (
      lines[index].includes("|") &&
      index + 1 < lines.length &&
      lines[index + 1].includes("-") &&
      TABLE_LINE.test(lines[index + 1])
    );
  }

  function startsBlock(index: number) {
    const line = lines[index];
    return (
      FENCE.test(line) ||
      HEADING.test(line) ||
      RULE.test(line) ||
      QUOTE.test(line) ||
      LIST_ITEM.test(line) ||
      isTable(index)
    );
  }

  function parseList(): Block {
    const first = LIST_ITEM.exec(lines[i])!;
    const indent = first[1].length;
    const isOrdered = first[3] !== undefined;
    const items: ListItem[] = [];

    while (i < lines.length) {
      const marker = LIST_ITEM.exec(lines[i]);
      if (!marker || RULE.test(lines[i])) break;
      if (
        marker[1].length < indent ||
        (marker[3] !== undefined) !== isOrdered
      ) {
        break;
      }
      // Everything that is indented further than the marker belongs to the item.
      const width = marker[1].length + marker[2].length + 1;
      const content = [lines[i].slice(width).trimStart()];
      const start = i++;
      content.push(
        ...takeWhile((next, index) => {
          if (!next.trim()) {
            const following = lines.slice(index).find((l) => l.trim());
            return !!following && indentOf(following) > indent;
          }
          if (indentOf(next) > marker[1].length) return true;
          // a paragraph that goes on without being indented
          return (
            index > start && !!lines[index - 1].trim() && !startsBlock(index)
          );
        }).map((next) => next.slice(Math.min(indentOf(next), width))),
      );
      // Blank lines between two items of the same list
      const next = lines.findIndex((l, index) => index >= i && l.trim());
      if (next > i && LIST_ITEM.test(lines[next])) i = next;

      const task = TASK.exec(content[0]);
      if (task) content[0] = content[0].slice(task[0].length);
      items.push({
        checked: task ? task[1] !== " " : null,
        blocks: parseLines(content, depth + 1),
      });
    }
    return {
      type: "list",
      ordered: isOrdered,
      start: Number(first[3] ?? 1),
      items,
    };
  }

  return blocks;
}

const indentOf = (line: string) => line.length - line.trimStart().length;

function closes(fence: string, line: string) {
  const text = line.trim();
  return text.length >= fence.length && text === fence[0].repeat(text.length);
}

function cells(row: string) {
  return row
    .trim()
    .replace(/^\||(?<!\\)\|$/g, "")
    .split(/(?<!\\)\|/)
    .map((cell) => cell.trim().replaceAll("\\|", "|"));
}

const INLINE = new RegExp(
  [
    /\\(?<escaped>[!-/:-@[-`{-~])/,
    /(?<!`)(?<ticks>`+)(?!`)(?<code>[\s\S]+?)(?<!`)\k<ticks>(?!`)/,
    /!\[(?<alt>[^\]]*)\]\(\s*<?(?<src>(?:[^\s()<>]|\([^\s()]*\))+)>?(?:\s+"[^"]*")?\s*\)/,
    /\[(?<text>(?:[^[\]\\]|\\.|\[[^\]]*\])+)\]\(\s*<?(?<href>(?:[^\s()<>]|\([^\s()]*\))+)>?(?:\s+"[^"]*")?\s*\)/,
    /<(?<auto>https?:\/\/[^\s<>]+)>/,
    /(?<bare>https?:\/\/[^\s<>()]*[^\s<>().,;:!?'"*])/,
    /\*\*(?!\s)(?<strong>[\s\S]+?)(?<!\s)\*\*(?!\*)/,
    /(?<!\w)__(?!\s)(?<strong2>[\s\S]+?)(?<!\s)__(?!\w)/,
    /\*(?![\s*])(?<emphasis>[\s\S]+?)(?<![\s*])\*(?!\*)/,
    /(?<!\w)_(?![\s_])(?<emphasis2>[\s\S]+?)(?<![\s_])_(?!\w)/,
    /~~(?!\s)(?<deleted>[\s\S]+?)(?<!\s)~~/,
    /(?<break> {2,}\n|\\\n)/,
  ]
    .map((part) => part.source)
    .join("|"),
  "g",
);

export function parseInline(text: string, depth = 0): Inline[] {
  if (depth > MAX_DEPTH) return [text];
  const nodes: Inline[] = [];
  const nested = (inner: string) => parseInline(inner, depth + 1);
  let end = 0;

  for (const match of text.matchAll(INLINE)) {
    if (match.index > end) nodes.push(text.slice(end, match.index));
    end = match.index + match[0].length;

    const groups = match.groups!;
    const strong = groups.strong ?? groups.strong2;
    const emphasis = groups.emphasis ?? groups.emphasis2;
    const address = groups.auto ?? groups.bare;
    if (groups.escaped) nodes.push(groups.escaped);
    else if (groups.code) {
      nodes.push({ type: "code", text: groups.code.replace(/^ (.+) $/, "$1") });
    } else if (groups.src) {
      nodes.push(
        /^https?:\/\//i.test(groups.src)
          ? { type: "image", src: groups.src, alt: groups.alt }
          : groups.alt,
      );
    } else if (groups.href) {
      const children = nested(groups.text);
      if (isSafeLink(groups.href)) {
        nodes.push({ type: "link", href: groups.href, children });
      } else nodes.push(...children);
    } else if (address) {
      nodes.push({ type: "link", href: address, children: [address] });
    } else if (strong) {
      nodes.push({ type: "strong", children: nested(strong) });
    } else if (emphasis) {
      nodes.push({ type: "emphasis", children: nested(emphasis) });
    } else if (groups.deleted) {
      nodes.push({ type: "deleted", children: nested(groups.deleted) });
    } else nodes.push({ type: "break" });
  }
  if (end < text.length) nodes.push(text.slice(end));
  return nodes;
}

/** Keeps `javascript:` and other schemes out of links. */
function isSafeLink(href: string) {
  return /^(https?:\/\/|mailto:|#|\/(?!\/))/i.test(href);
}
