import { type ReactNode, useMemo } from "react";
import {
  type Block,
  parseBlocks,
  parseInline,
  type Inline,
} from "@/src/parseMarkdown";

/**
 * Shows Markdown. The text becomes React elements and never HTML, so tags in
 * it appear as plain text and nothing has to be sanitised.
 */
export function Markdown({ children }: { children: string }) {
  const blocks = useMemo(() => parseBlocks(children), [children]);
  return (
    <div className="flex min-w-0 flex-col gap-3 text-base/relaxed wrap-anywhere [&>:first-child]:mt-0">
      {blocks.map(renderBlock)}
    </div>
  );
}

const HEADINGS = {
  1: "mt-3 text-xl/7 font-medium",
  2: "mt-2 text-[19px]/6 font-medium",
  3: "mt-2 text-base font-medium",
} as const;

function renderBlock(block: Block, key: number): ReactNode {
  switch (block.type) {
    case "heading": {
      // The page has the title (h1) and the section (h2) above the text.
      const Tag = `h${Math.min(block.level + 2, 6)}` as "h3";
      return (
        <Tag key={key} className={HEADINGS[Math.min(block.level, 3) as 1]}>
          {inline(block.text)}
        </Tag>
      );
    }
    case "paragraph":
      return <p key={key}>{inline(block.text)}</p>;
    case "code":
      return (
        <pre
          key={key}
          tabIndex={0}
          className="overflow-x-auto rounded-control border border-line bg-surface-muted p-3 font-mono text-[13px]/5 wrap-normal"
        >
          <code>{block.text}</code>
        </pre>
      );
    case "quote":
      return (
        <blockquote
          key={key}
          className="flex flex-col gap-3 border-l-4 border-line-strong pl-4 text-fg-muted"
        >
          {block.blocks.map(renderBlock)}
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
            <li
              key={index}
              className={item.checked === null ? "" : "-ml-5 list-none"}
            >
              {item.checked !== null && (
                <span
                  role="img"
                  aria-label={item.checked ? "Done" : "Open"}
                  className="mr-1.5"
                >
                  {item.checked ? "☑" : "☐"}
                </span>
              )}
              {item.blocks.map((child, childIndex) =>
                // The text of an item needs no paragraph around it.
                child.type === "paragraph" && childIndex === 0
                  ? inline(child.text)
                  : renderBlock(child, childIndex),
              )}
            </li>
          ))}
        </Tag>
      );
    }
    case "table":
      return (
        <div key={key} tabIndex={0} className="overflow-x-auto">
          <table className="border-collapse text-[15px] wrap-normal">
            <thead>
              <tr>
                {block.header.map((cell, index) => (
                  <th
                    key={index}
                    className="border border-line-strong bg-surface-muted px-3 py-1.5 text-left font-medium"
                  >
                    {inline(cell)}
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
                      className="border border-line-strong px-3 py-1.5"
                    >
                      {inline(row[column] ?? "")}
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

function inline(text: string) {
  return parseInline(text).map(renderInline);
}

function renderInline(node: Inline, key: number): ReactNode {
  if (typeof node === "string") return node;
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
          {node.children.map(renderInline)}
        </strong>
      );
    case "emphasis":
      return <em key={key}>{node.children.map(renderInline)}</em>;
    case "deleted":
      return <del key={key}>{node.children.map(renderInline)}</del>;
    case "link": {
      const isExternal = !/^[/#]/.test(node.href);
      return (
        <a
          key={key}
          href={node.href}
          className="text-primary underline hover:text-nav-active"
          {...(isExternal && { target: "_blank", rel: "noopener noreferrer" })}
        >
          {node.children.map(renderInline)}
        </a>
      );
    }
    case "image":
      // Pictures are on other sites, which the Content-Security-Policy keeps
      // from learning who reads this.
      return (
        <a
          key={key}
          href={node.src}
          target="_blank"
          rel="noopener noreferrer"
          className="text-primary underline hover:text-nav-active"
        >
          {node.alt || "Picture"}
        </a>
      );
    case "break":
      return <br key={key} />;
  }
}
