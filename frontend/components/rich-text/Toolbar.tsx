import {
  Code,
  FormatAlignCenter,
  FormatAlignJustify,
  FormatAlignLeft,
  FormatAlignRight,
  FormatBold,
  FormatItalic,
  FormatListBulleted,
  FormatListNumbered,
  FormatQuote,
  FormatUnderlined,
  LooksOne,
  LooksTwo,
  PermMedia,
  type SvgIconComponent,
} from "@mui/icons-material";
import { ToggleButton } from "@mui/material";
import {
  Editor,
  Element as SlateElement,
  type Node as SlateNode,
  Transforms,
} from "slate";
import { ReactEditor, useSlate } from "slate-react";
import type { AlignType, BlockType, ListType, MarkType } from "./slateText";

const MARKS: [MarkType, string, SvgIconComponent][] = [
  ["bold", "Bold", FormatBold],
  ["italic", "Italic", FormatItalic],
  ["underline", "Underlined", FormatUnderlined],
  ["code", "Code", Code],
];
const BLOCKS: [BlockType | ListType, string, SvgIconComponent][] = [
  ["heading-one", "Large heading", LooksOne],
  ["heading-two", "Small heading", LooksTwo],
  ["block-quote", "Quote", FormatQuote],
  ["numbered-list", "Numbered list", FormatListNumbered],
  ["bulleted-list", "Bulleted list", FormatListBulleted],
];
const ALIGNMENTS: [AlignType, string, SvgIconComponent][] = [
  ["left", "Align left", FormatAlignLeft],
  ["center", "Centre", FormatAlignCenter],
  ["right", "Align right", FormatAlignRight],
  ["justify", "Justify", FormatAlignJustify],
];

/** Formatting buttons in one row, which scrolls on narrow screens. */
export function Toolbar({
  onInsertMedia,
  className,
}: {
  onInsertMedia: () => void;
  className?: string;
}) {
  const editor = useSlate();

  return (
    <div
      role="toolbar"
      aria-label="Formatting"
      className={`no-scrollbar overflow-x-auto border-line p-1 ${className ?? ""}`}
    >
      {MARKS.map(([mark, label, Icon]) => (
        <ToolbarButton
          key={mark}
          label={label}
          Icon={Icon}
          selected={isMarkActive(editor, mark)}
          onClick={() => toggleMark(editor, mark)}
        />
      ))}
      <ToolbarButton
        label="Insert media"
        Icon={PermMedia}
        selected={false}
        onClick={onInsertMedia}
        keepsFocus={false}
      />
      {BLOCKS.map(([type, label, Icon]) => (
        <ToolbarButton
          key={type}
          label={label}
          Icon={Icon}
          selected={isElementActive(editor, (node) => node.type === type)}
          onClick={() => toggleBlock(editor, type)}
        />
      ))}
      {ALIGNMENTS.map(([align, label, Icon]) => (
        <ToolbarButton
          key={align}
          label={label}
          Icon={Icon}
          selected={isElementActive(editor, (node) => node.align === align)}
          onClick={() => toggleAlignment(editor, align)}
        />
      ))}
    </div>
  );
}

function ToolbarButton({
  label,
  Icon,
  selected,
  onClick,
  keepsFocus = true,
}: {
  label: string;
  Icon: SvgIconComponent;
  selected: boolean;
  onClick: () => void;
  keepsFocus?: boolean;
}) {
  const editor = useSlate();
  return (
    <ToggleButton
      value={label}
      size="small"
      selected={selected}
      aria-label={label}
      title={label}
      // Pressing a button must not take the selection away from the text.
      onMouseDown={(event) => event.preventDefault()}
      onClick={() => {
        onClick();
        if (keepsFocus) ReactEditor.focus(editor);
      }}
      sx={{
        flex: "none",
        border: 0,
        // so wide that the last one is cut off, which shows that more follow
        minWidth: { xs: 48, md: 36 },
        minHeight: { xs: 44, md: 36 },
      }}
    >
      <Icon fontSize="small" />
    </ToggleButton>
  );
}

const isList = (type: string): type is ListType =>
  type === "numbered-list" || type === "bulleted-list";

function isElementActive(
  editor: Editor,
  matches: (element: SlateElement) => boolean,
) {
  const { selection } = editor;
  if (!selection) return false;
  const [match] = Editor.nodes(editor, {
    at: Editor.unhangRange(editor, selection),
    match: (node: SlateNode) =>
      !Editor.isEditor(node) && SlateElement.isElement(node) && matches(node),
  });
  return !!match;
}

function isMarkActive(editor: Editor, mark: MarkType) {
  return Editor.marks(editor)?.[mark] === true;
}

export function toggleMark(editor: Editor, mark: MarkType) {
  if (isMarkActive(editor, mark)) Editor.removeMark(editor, mark);
  else Editor.addMark(editor, mark, true);
}

function toggleBlock(editor: Editor, type: BlockType | ListType) {
  const isActive = isElementActive(editor, (node) => node.type === type);
  Transforms.unwrapNodes(editor, {
    match: (node) =>
      !Editor.isEditor(node) &&
      SlateElement.isElement(node) &&
      isList(node.type),
    split: true,
  });
  Transforms.setNodes<SlateElement>(editor, {
    type: isActive ? "paragraph" : isList(type) ? "list-item" : type,
  });
  if (!isActive && isList(type)) {
    Transforms.wrapNodes(editor, { type, children: [] });
  }
}

function toggleAlignment(editor: Editor, align: AlignType) {
  const isActive = isElementActive(editor, (node) => node.align === align);
  Transforms.setNodes<SlateElement>(editor, {
    align: isActive ? undefined : align,
  });
}
