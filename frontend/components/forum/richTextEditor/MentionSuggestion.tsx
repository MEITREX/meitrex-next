import type { UserRoleInCourse } from "@/__generated__/ForumApiForumMembersQuery.graphql";
import { computePosition, flip, offset, shift } from "@floating-ui/dom";
import Mention, { type MentionNodeAttrs } from "@tiptap/extension-mention";
import { ReactRenderer } from "@tiptap/react";
import type { SuggestionOptions, SuggestionProps } from "@tiptap/suggestion";
import { type Ref, useImperativeHandle, useState } from "react";
import { StaffRole } from "../authors/StaffRole";

export type MentionedUser = {
  id: string;
  name: string;
  /** Only for those who teach the course. */
  role?: UserRoleInCourse;
};

type Props = SuggestionProps<MentionedUser, MentionNodeAttrs>;
type ListHandle = { onKeyDown: (event: KeyboardEvent) => boolean };

const MAX_ITEMS = 6;

/** The names that match what was typed after the "@". */
function MentionList({
  items,
  command,
  ref,
}: Pick<Props, "items" | "command"> & { ref?: Ref<ListHandle> }) {
  const [selected, setSelected] = useState(0);
  // The list gets shorter while the user types.
  const index = Math.min(selected, items.length - 1);

  const choose = ({ id, name }: MentionedUser) => command({ id, label: name });

  // The keyboard focus stays in the editor, which passes the keys on.
  useImperativeHandle(ref, () => ({
    onKeyDown({ key }) {
      if (items.length === 0) return false;
      if (key === "ArrowUp") {
        setSelected((index + items.length - 1) % items.length);
      } else if (key === "ArrowDown") {
        setSelected((index + 1) % items.length);
      } else if (key === "Enter" || key === "Tab") {
        choose(items[index]);
      } else return false;
      return true;
    },
  }));

  return (
    <ul
      role="listbox"
      aria-label="Members"
      className="max-w-[90vw] min-w-48 overflow-hidden rounded-box border border-line-strong bg-surface p-1 shadow-popover"
    >
      {items.length === 0 && (
        <li className="max-w-72 px-3 py-2 text-fg-muted">
          Nobody found. You can mention people who have written in this forum,
          and those who teach the course.
        </li>
      )}
      {items.map((user, itemIndex) => (
        <li
          key={user.id}
          role="option"
          aria-selected={itemIndex === index}
          // The editor would lose the focus, and phones close the keyboard.
          onPointerDown={(event) => event.preventDefault()}
          onMouseDown={(event) => event.preventDefault()}
          onClick={() => choose(user)}
          className={`flex min-h-tap cursor-pointer items-center gap-1.5 rounded-control px-3 wrap-anywhere hover:bg-surface-hover ${
            itemIndex === index ? "bg-surface-hover" : ""
          }`}
        >
          {user.name}
          <StaffRole role={user.role} />
        </li>
      ))}
    </ul>
  );
}

/** Mentions with "@" for the users that `getUsers` returns at the time. */
export function createMentionExtension(
  getUsers: () => readonly MentionedUser[],
) {
  const suggestion: Partial<
    SuggestionOptions<MentionedUser, MentionNodeAttrs>
  > = {
    items: ({ query }) =>
      getUsers()
        .filter(({ name }) => name.toLowerCase().includes(query.toLowerCase()))
        .slice(0, MAX_ITEMS),

    render: () => {
      let list: ReactRenderer<ListHandle> | undefined;

      const place = ({ clientRect }: Props) => {
        const element = list?.element;
        const rect = clientRect?.();
        if (!element || !rect) return;
        void computePosition({ getBoundingClientRect: () => rect }, element, {
          placement: "bottom-start",
          middleware: [offset(8), flip(), shift({ padding: 8 })],
        }).then(({ x, y }) => {
          element.style.left = `${x}px`;
          element.style.top = `${y}px`;
        });
      };

      return {
        onStart: (props) => {
          list = new ReactRenderer(MentionList, {
            props,
            editor: props.editor,
          });
          Object.assign(list.element.style, {
            position: "absolute",
            top: "0",
            left: "0",
            width: "max-content",
            zIndex: "9999",
          });
          document.body.appendChild(list.element);
          place(props);
        },
        onUpdate: (props) => {
          list?.updateProps(props);
          place(props);
        },
        onKeyDown: ({ event }) => {
          if (event.key === "Escape") {
            list?.element.remove();
            return true;
          }
          return list?.ref?.onKeyDown(event) ?? false;
        },
        onExit: () => {
          list?.element.remove();
          list?.destroy();
          list = undefined;
        },
      };
    },
  };

  return Mention.configure({
    HTMLAttributes: { class: "mention" },
    suggestion,
  });
}
