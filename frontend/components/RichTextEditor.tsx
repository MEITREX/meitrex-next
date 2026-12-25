import { MediaRecordSelector$key } from "@/__generated__/MediaRecordSelector.graphql";
import { Delete } from "@mui/icons-material";
import { IconButton } from "@mui/material";
import { isHotkey } from "is-hotkey";
import { useEffect, useId, useRef, useState } from "react";
import { createEditor, Transforms } from "slate";
import { withHistory } from "slate-history";
import {
  Editable,
  ReactEditor,
  RenderElementProps,
  RenderLeafProps,
  Slate,
  useFocused,
  useSelected,
  useSlateStatic,
  withReact,
} from "slate-react";
import { MediaRecordSelector } from "./MediaRecordSelector";
import {
  BlockElement,
  MediaRecord,
  TextLeaf,
} from "./rich-text/RichTextElements";
import {
  type MarkType,
  parseRichText,
  withMediaRecords,
} from "./rich-text/slateText";
import { Toolbar, toggleMark } from "./rich-text/Toolbar";

export { InlineRichText, RenderRichText } from "./rich-text/RenderRichText";
export {
  contentOrNull,
  hasContent,
  serializeToText,
} from "./rich-text/slateText";

const HOTKEYS: Record<string, MarkType> = {
  "mod+b": "bold",
  "mod+i": "italic",
  "mod+u": "underline",
  "mod+`": "code",
};

/**
 * Text field with formatting and media records. It keeps its own state:
 * `initialValue` is only read once, so give editors in a list a stable `key`.
 */
export function RichTextEditor({
  initialValue,
  onChange,
  className,
  label,
  required,
  placeholder,
  _allRecords,
  autoFocus,
}: {
  initialValue?: string | undefined;
  onChange: (val: string) => void;
  className?: string;
  label?: string;
  required?: boolean;
  placeholder?: string;
  _allRecords: MediaRecordSelector$key;
  autoFocus?: boolean;
}) {
  const labelId = useId();
  const [editor] = useState(() =>
    withMediaRecords(withHistory(withReact(createEditor()))),
  );
  const [initialContent] = useState(() => parseRichText(initialValue ?? ""));
  const [isSelectorOpen, setSelectorOpen] = useState(false);

  // Inserted only after the dialog is gone: it keeps the focus while it is
  // open, and then the browser brings back the old selection.
  const chosenRecordId = useRef<string | null>(null);
  useEffect(() => {
    const id = chosenRecordId.current;
    if (isSelectorOpen || id === null) return;
    chosenRecordId.current = null;
    ReactEditor.focus(editor);
    Transforms.insertNodes(editor, [
      { type: "mediaRecord", id, children: [{ text: "" }] },
      // otherwise nothing could be written below the record
      { type: "paragraph", children: [{ text: "" }] },
    ]);
  }, [editor, isSelectorOpen]);

  return (
    <div className={`w-full max-w-full sm:w-[560px] ${className ?? ""}`}>
      {label && (
        <div id={labelId} className="mb-1 text-[13px]/[18px] text-fg-muted">
          {label}
          {required && " *"}
        </div>
      )}
      <Slate
        editor={editor}
        initialValue={initialContent}
        onChange={(content) => {
          const isChanged = editor.operations.some(
            (operation) => operation.type !== "set_selection",
          );
          if (isChanged) onChange(JSON.stringify(content));
        }}
      >
        <div className="group relative rounded-control border border-line-control bg-surface focus-within:border-primary focus-within:ring-1 focus-within:ring-primary">
          {/* It floats: if it took space, everything below would move when the
              focus leaves, and the click that did it would miss its target. */}
          <Toolbar
            className="absolute inset-x-0 bottom-full z-10 mb-1 hidden rounded-control border bg-surface shadow-popover group-focus-within:flex"
            onInsertMedia={() => setSelectorOpen(true)}
          />
          <Editable
            className="min-h-tap px-3 py-2.5 text-base wrap-anywhere outline-hidden wide:text-[15px]"
            aria-labelledby={label ? labelId : undefined}
            aria-label={label ? undefined : (placeholder ?? "Text")}
            renderElement={(props) => <EditorElement {...props} />}
            renderLeaf={(props) => <EditorLeaf {...props} />}
            placeholder={placeholder}
            spellCheck
            autoFocus={autoFocus}
            onKeyDown={(event) => {
              for (const [hotkey, mark] of Object.entries(HOTKEYS)) {
                if (isHotkey(hotkey, event.nativeEvent)) {
                  event.preventDefault();
                  toggleMark(editor, mark);
                }
              }
            }}
          />
        </div>
      </Slate>
      {isSelectorOpen && (
        <MediaRecordSelector
          isOpen
          onClose={() => setSelectorOpen(false)}
          onSelect={(record) => {
            chosenRecordId.current = record.id;
            setSelectorOpen(false);
          }}
          mode="single"
          _mediaRecords={_allRecords}
        />
      )}
    </div>
  );
}

function EditorElement({ element, attributes, children }: RenderElementProps) {
  if (element.type === "mediaRecord") {
    return (
      <EditorMediaRecord element={element} attributes={attributes}>
        {children}
      </EditorMediaRecord>
    );
  }
  return (
    <BlockElement element={element} attributes={attributes}>
      {children}
    </BlockElement>
  );
}

function EditorMediaRecord({
  element,
  attributes,
  children,
}: RenderElementProps) {
  const editor = useSlateStatic();
  const isSelected = useSelected();
  const isFocused = useFocused();
  if (element.type !== "mediaRecord") return null;

  return (
    <div {...attributes}>
      <div
        contentEditable={false}
        className={`my-1 rounded-control border p-1 ${
          isSelected && isFocused ? "border-primary" : "border-line"
        }`}
      >
        <IconButton
          aria-label="Remove media"
          onClick={() =>
            Transforms.removeNodes(editor, {
              at: ReactEditor.findPath(editor, element),
            })
          }
        >
          <Delete />
        </IconButton>
        <MediaRecord id={element.id} />
      </div>
      {children}
    </div>
  );
}

function EditorLeaf({ leaf, attributes, children }: RenderLeafProps) {
  return (
    <TextLeaf leaf={leaf} attributes={{ ...attributes }}>
      {children}
    </TextLeaf>
  );
}
