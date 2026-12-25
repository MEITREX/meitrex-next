import { Fragment } from "react";
import { type Descendant, Text as SlateText } from "slate";
import { BlockElement, MediaRecord, TextLeaf } from "./RichTextElements";
import { parseRichText } from "./slateText";

type Props = {
  value: string | null | undefined;
  className?: string;
};

/** Shows rich text as blocks. */
export function RenderRichText({ value, className }: Props) {
  if (!value) return null;

  return (
    <div className={`min-w-0 wrap-anywhere ${className ?? ""}`}>
      {parseRichText(value).map((node, i) => (
        <RichTextNode key={i} node={node} />
      ))}
    </div>
  );
}

/** Shows rich text within a line: paragraphs become line breaks. */
export function InlineRichText({ value }: { value: string }) {
  return parseRichText(value).map((node, i) => (
    <Fragment key={i}>
      {i > 0 && <br />}
      {!SlateText.isText(node) && node.type === "paragraph" ? (
        node.children.map((child, j) => <RichTextNode key={j} node={child} />)
      ) : (
        <RichTextNode node={node} />
      )}
    </Fragment>
  ));
}

function RichTextNode({ node }: { node: Descendant }) {
  if (SlateText.isText(node)) {
    return <TextLeaf leaf={node}>{node.text}</TextLeaf>;
  }
  if (node.type === "mediaRecord") return <MediaRecord id={node.id} />;
  return (
    <BlockElement element={node}>
      {node.children.map((child, i) => (
        <RichTextNode key={i} node={child} />
      ))}
    </BlockElement>
  );
}
