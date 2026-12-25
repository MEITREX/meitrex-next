import {
  Code,
  FormatBold,
  FormatItalic,
  FormatListBulleted,
  FormatListNumbered,
  FormatUnderlined,
  Redo,
  type SvgIconComponent,
  Undo,
} from "@mui/icons-material";
import { IconButton, Tooltip } from "@mui/material";
import { type Editor, EditorContent, useEditor } from "@tiptap/react";
import StarterKit from "@tiptap/starter-kit";
import { useParams } from "@/src/navigation";
import { useEffect, useState } from "react";
import "./ContentViewer.css";
import { createMentionExtension } from "./MentionSuggestion";
import { useMentionableUsers } from "./useMentionableUsers";

type Tool = {
  label: string;
  icon: SvgIconComponent;
  /** Name of the format, for tools that switch one on and off. */
  format?: string;
  run: (editor: Editor) => void;
};

const tools: Tool[] = [
  {
    label: "Bold",
    icon: FormatBold,
    format: "bold",
    run: (editor) => editor.chain().focus().toggleBold().run(),
  },
  {
    label: "Italic",
    icon: FormatItalic,
    format: "italic",
    run: (editor) => editor.chain().focus().toggleItalic().run(),
  },
  {
    label: "Underline",
    icon: FormatUnderlined,
    format: "underline",
    run: (editor) => editor.chain().focus().toggleUnderline().run(),
  },
  {
    label: "Bullet list",
    icon: FormatListBulleted,
    format: "bulletList",
    run: (editor) => editor.chain().focus().toggleBulletList().run(),
  },
  {
    label: "Numbered list",
    icon: FormatListNumbered,
    format: "orderedList",
    run: (editor) => editor.chain().focus().toggleOrderedList().run(),
  },
  {
    label: "Code block",
    icon: Code,
    format: "codeBlock",
    run: (editor) => editor.chain().focus().toggleCodeBlock().run(),
  },
  {
    label: "Undo",
    icon: Undo,
    run: (editor) => editor.chain().focus().undo().run(),
  },
  {
    label: "Redo",
    icon: Redo,
    run: (editor) => editor.chain().focus().redo().run(),
  },
];

/** Editor for formatted text, with mentions of the members of the course. */
export default function TextEditor({
  onContentChange,
  initialContent,
  label = "Text",
  autoFocus = false,
}: {
  onContentChange?: (html: string) => void;
  initialContent?: string;
  /** Read by screen readers. */
  label?: string;
  autoFocus?: boolean;
}) {
  const { courseId } = useParams<{ courseId?: string }>();
  const users = useMentionableUsers(courseId);
  const [extensions] = useState(() => [
    // version 3 of the starter kit adds links; keep them off as before
    StarterKit.configure({ link: false }),
    createMentionExtension(() => users.current),
  ]);

  const editor = useEditor({
    extensions,
    // the toolbar shows which formats are active at the cursor
    shouldRerenderOnTransaction: true,
    immediatelyRender: false,
    autofocus: autoFocus ? "end" : false,
    content: initialContent || "<p></p>",
    editorProps: {
      attributes: {
        class: "prose-styles min-h-32 px-3.5 py-3 outline-hidden",
        role: "textbox",
        "aria-multiline": "true",
      },
    },
    onUpdate: ({ editor }) => onContentChange?.(editor.getHTML()),
  });

  useEffect(() => {
    editor?.view.dom.setAttribute("aria-label", label);
  }, [editor, label]);

  if (!editor) return null;

  return (
    <div className="w-full min-w-0 overflow-hidden rounded-box border border-line-strong bg-surface focus-within:border-primary focus-within:ring-1 focus-within:ring-primary">
      <div
        role="toolbar"
        aria-label="Formatting"
        className="flex overflow-x-auto border-b border-line px-1"
      >
        {tools.map(({ label, icon: Icon, format, run }) => {
          const isActive = format ? editor.isActive(format) : undefined;
          return (
            <Tooltip key={label} title={label}>
              <IconButton
                aria-label={label}
                aria-pressed={isActive}
                color={isActive ? "primary" : "default"}
                // Otherwise phones close the keyboard for a moment.
                onMouseDown={(event) => event.preventDefault()}
                onClick={() => run(editor)}
                sx={{ flex: "none" }}
              >
                <Icon />
              </IconButton>
            </Tooltip>
          );
        })}
      </div>
      <EditorContent
        editor={editor}
        className="max-h-[50dvh] overflow-y-auto max-wide:text-base"
      />
    </div>
  );
}
