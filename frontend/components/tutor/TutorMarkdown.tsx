import {
  type Block,
  type Inline,
  parseBlocks,
  parseInline,
} from "@/src/parseMarkdown";
import { Link } from "@/src/navigation";
import { type ReactNode, useMemo } from "react";
import { MARKER, numbersIn } from "./sources";

/**
 * Shows an answer of the tutor. The text comes from a language model that has
 * read uploaded files, so it is not trusted: tags stay text, images are not
 * loaded, and only links into the platform can be clicked.
 *
 * `renderCitation` gets the number of a marker such as [S3] and how many
 * markers with this number came before it.
 */
export function TutorMarkdown({
  text,
  renderCitation,
  onNavigate,
}: {
  text: string;
  renderCitation?: (number: number, occurrence: number) => ReactNode;
  onNavigate?: () => void;
}) {
  const content = useMemo(
    () => new Renderer(renderCitation, onNavigate).blocks(parseBlocks(text)),
    [text, renderCitation, onNavigate],
  );
  return (
    <div className="flex min-w-0 flex-col gap-3 leading-relaxed wrap-anywhere">
      {content}
    </div>
  );
}

/** Lives for one pass over the text, because it counts the markers. */
class Renderer {
  private readonly seen = new Map<number, number>();

  constructor(
    private readonly renderCitation?: (
      number: number,
      occurrence: number,
    ) => ReactNode,
    private readonly onNavigate?: () => void,
  ) {}

  blocks(blocks: Block[]): ReactNode[] {
    return blocks.map((block, index) => this.block(block, index));
  }

  private block(block: Block, key: number): ReactNode {
    switch (block.type) {
      case "heading":
        return (
          <h4 key={key} className="mt-1 text-base font-medium">
            {this.inline(block.text)}
          </h4>
        );
      case "paragraph":
        return <p key={key}>{this.inline(block.text)}</p>;
      case "code":
        return (
          <pre
            key={key}
            tabIndex={0}
            className="overflow-x-auto rounded-control bg-surface-muted p-3 font-mono text-[13px]/5 wrap-normal"
          >
            <code>{block.text}</code>
          </pre>
        );
      case "quote":
        return (
          <blockquote
            key={key}
            className="flex flex-col gap-3 border-l-4 border-line-strong pl-3 text-fg-muted"
          >
            {this.blocks(block.blocks)}
          </blockquote>
        );
      case "list": {
        const Tag = block.ordered ? "ol" : "ul";
        return (
          <Tag
            key={key}
            start={block.ordered ? block.start : undefined}
            className={`flex flex-col gap-1 pl-6 ${block.ordered ? "list-decimal" : "list-disc"}`}
          >
            {block.items.map((item, index) => (
              <li key={index}>
                {item.checked !== null && (item.checked ? "[x] " : "[ ] ")}
                {item.blocks.map((child, childIndex) =>
                  // The text of an item needs no paragraph around it.
                  child.type === "paragraph" && childIndex === 0 ? (
                    <span key={childIndex}>{this.inline(child.text)}</span>
                  ) : (
                    <div key={childIndex} className="mt-1">
                      {this.block(child, childIndex)}
                    </div>
                  ),
                )}
              </li>
            ))}
          </Tag>
        );
      }
      case "table":
        return (
          <div key={key} tabIndex={0} className="overflow-x-auto">
            <table className="border-collapse text-sm wrap-normal">
              <thead>
                <tr>
                  {block.header.map((cell, index) => (
                    <th
                      key={index}
                      className="border border-line-strong bg-surface-muted px-2.5 py-1.5 text-left font-medium"
                    >
                      {this.inline(cell)}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {block.rows.map((row, index) => (
                  <tr key={index}>
                    {block.header.map((_, column) => (
                      <td
                        key={column}
                        className="border border-line-strong px-2.5 py-1.5"
                      >
                        {this.inline(row[column] ?? "")}
                      </td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        );
      case "rule":
        return <hr key={key} className="border-line-strong" />;
    }
  }

  private inline(text: string): ReactNode[] {
    return this.nodes(parseInline(text));
  }

  private nodes(nodes: Inline[]): ReactNode[] {
    return nodes.map((node, index) => this.node(node, index));
  }

  private node(node: Inline, key: number): ReactNode {
    if (typeof node === "string") {
      return <span key={key}>{this.withCitations(node)}</span>;
    }
    switch (node.type) {
      case "code":
        return (
          <code
            key={key}
            className="rounded-[5px] bg-surface-muted px-1.5 py-px font-mono text-[0.92em]"
          >
            {node.text}
          </code>
        );
      case "strong":
        return (
          <strong key={key} className="font-medium">
            {this.nodes(node.children)}
          </strong>
        );
      case "emphasis":
        return <em key={key}>{this.nodes(node.children)}</em>;
      case "deleted":
        return <del key={key}>{this.nodes(node.children)}</del>;
      case "break":
        return <br key={key} />;
      case "image":
        return (
          <span key={key}>
            {node.alt || "Image"} ({node.src})
          </span>
        );
      case "link": {
        const path = pathInPlatform(node.href);
        if (path) {
          return (
            <Link
              key={key}
              href={path}
              onClick={this.onNavigate}
              className="text-primary underline hover:text-nav-active"
            >
              {this.nodes(node.children)}
            </Link>
          );
        }
        // The address is shown, so that nobody is led somewhere unknown.
        const isAddress = node.children[0] === node.href;
        return (
          <span key={key}>
            {this.nodes(node.children)}
            {!isAddress && ` (${node.href})`}
          </span>
        );
      }
    }
  }

  private withCitations(text: string): ReactNode[] {
    const parts: ReactNode[] = [];
    let end = 0;
    for (const match of text.matchAll(MARKER)) {
      parts.push(text.slice(end, match.index));
      end = match.index + match[0].length;
      for (const number of numbersIn(match[0])) {
        const occurrence = this.seen.get(number) ?? 0;
        this.seen.set(number, occurrence + 1);
        parts.push(
          <span key={`${match.index}-${number}`}>
            {this.renderCitation?.(number, occurrence)}
          </span>,
        );
      }
    }
    parts.push(text.slice(end));
    return parts;
  }
}

const PAGES = /^\/(?:courses|search|items|profile|settings)(?:[/?#]|$)/;

/** The path of a link to one of our own pages, otherwise null. */
function pathInPlatform(href: string): string | null {
  try {
    const url = new URL(href, window.location.origin);
    const path = url.pathname + url.search + url.hash;
    return url.origin === window.location.origin && PAGES.test(path)
      ? path
      : null;
  } catch {
    return null;
  }
}
