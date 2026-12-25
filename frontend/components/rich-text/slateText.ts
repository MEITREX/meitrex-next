import {
  type BaseEditor,
  type Descendant,
  type Editor,
  Node as SlateNode,
  Text as SlateText,
} from "slate";
import type { HistoryEditor } from "slate-history";
import type { ReactEditor } from "slate-react";

export type AlignType = "left" | "center" | "right" | "justify";
export type ListType = "numbered-list" | "bulleted-list";
export type BlockType =
  "block-quote" | "heading-one" | "heading-two" | "list-item" | "paragraph";
export type MarkType = "bold" | "code" | "italic" | "underline";

export type CustomElement =
  | {
      type: BlockType | ListType;
      children: CustomText[];
      align?: AlignType;
    }
  | {
      type: "mediaRecord";
      id: string;
      children: CustomText[];
      align?: AlignType;
    };

export type CustomText = { text: string } & { [mark in MarkType]?: true };

declare module "slate" {
  interface CustomTypes {
    Editor: BaseEditor & ReactEditor & HistoryEditor;
    Element: CustomElement;
    Text: CustomText;
  }
}

const paragraph = (text: string): Descendant => ({
  type: "paragraph",
  children: [{ text }],
});

/**
 * Rich text is stored as SlateJS JSON, usually as a string. Anything else, for
 * example text that was imported, is shown as plain paragraphs.
 */
export function parseRichText(value: unknown): Descendant[] {
  let parsed = value;
  if (typeof value === "string") {
    try {
      parsed = JSON.parse(value);
    } catch {
      // plain text
    }
  }
  if (
    Array.isArray(parsed) &&
    parsed.length > 0 &&
    parsed.every((node) => SlateNode.isNode(node))
  ) {
    return parsed as Descendant[];
  }
  const text =
    typeof value === "string" && !Array.isArray(parsed)
      ? typeof parsed === "string"
        ? parsed
        : value
      : "";
  return text.split("\n").map(paragraph);
}

/** The text without formatting; media records are left out. */
export function serializeToText(value: string | null | undefined): string {
  return parseRichText(value)
    .flatMap((node) =>
      SlateText.isText(node)
        ? [node.text]
        : Array.from(SlateNode.texts(node), ([text]) => text.text),
    )
    .join("\n");
}

/** True if there is text or a media record. */
export function hasContent(value: string | null | undefined): boolean {
  if (!value) return false;
  return (
    serializeToText(value).trim() !== "" ||
    parseRichText(value).some(
      (node) => !SlateText.isText(node) && node.type === "mediaRecord",
    )
  );
}

/** For optional texts: null instead of an empty document. */
export function contentOrNull(value: string | null | undefined): string | null {
  return value && hasContent(value) ? value : null;
}

/** Without spaces and empty paragraphs at the start and the end. */
export function trimRichText(value: string): string {
  return JSON.stringify(
    trimSide(trimSide(parseRichText(value), "start"), "end"),
  );
}

function trimSide(nodes: Descendant[], side: "start" | "end"): Descendant[] {
  const isStart = side === "start";
  const node = isStart ? nodes[0] : nodes.at(-1);
  const others = isStart ? nodes.slice(1) : nodes.slice(0, -1);
  if (!node || (!SlateText.isText(node) && node.type === "mediaRecord")) {
    return nodes;
  }
  const trimmed: Descendant = SlateText.isText(node)
    ? { ...node, text: isStart ? node.text.trimStart() : node.text.trimEnd() }
    : { ...node, children: trimSide(node.children, side) as CustomText[] };
  if (others.length > 0 && !hasContent(JSON.stringify([trimmed]))) {
    return trimSide(others, side);
  }
  return isStart ? [trimmed, ...others] : [...others, trimmed];
}

/** Media records cannot contain text. */
export function withMediaRecords(editor: Editor): Editor {
  const { isVoid } = editor;
  editor.isVoid = (element) =>
    element.type === "mediaRecord" || isVoid(element);
  return editor;
}
