import { type RefObject, useEffect } from "react";

const ITEM = "[data-focus-item]";
const FOCUSABLE = "a[href], button:not(:disabled), [tabindex='0']";

/**
 * Keeps the keyboard in a list whose items can go away: when the element with
 * the focus is removed, the next item gets it, or the last one if there is no
 * next, or else the item around them. Mark items with `data-focus-item`; they
 * can be nested.
 */
export function useKeepFocus(rootRef: RefObject<HTMLElement | null>) {
  useEffect(() => {
    const root = rootRef.current;
    if (!root) return;
    let last: Element | null = null;
    /** The items around `last` and where they are, the innermost first. */
    let places: { item: Element; parent: Element; index: number }[] = [];

    const itemsIn = (parent: Element) =>
      [...parent.children].filter((child) => child.matches(ITEM));

    function remember({ target }: FocusEvent) {
      last = target as Element;
      places = [];
      let item = last.closest(ITEM);
      while (item && root!.contains(item)) {
        const parent = item.parentElement!;
        places.push({ item, parent, index: itemsIn(parent).indexOf(item) });
        item = parent.closest(ITEM);
      }
    }

    function restore() {
      // Only if it was lost, not if the user has moved on.
      if (!last || last.isConnected) return;
      if (document.activeElement !== document.body) return;
      for (const { item, parent, index } of places) {
        const target = item.isConnected
          ? item
          : parent.isConnected
            ? (itemsIn(parent)[index] ?? itemsIn(parent).at(-1))
            : undefined;
        if (!target) continue;
        const control = target.querySelector<HTMLElement>(FOCUSABLE);
        if (control) control.focus();
        else {
          // All its buttons are disabled, maybe only until the request is over.
          target.setAttribute("tabindex", "-1");
          (target as HTMLElement).focus();
        }
        return;
      }
      // The list is empty now, and what fills it is at the end.
      [...root!.querySelectorAll<HTMLElement>(FOCUSABLE)].at(-1)?.focus();
    }

    const observer = new MutationObserver(restore);
    observer.observe(root, { childList: true, subtree: true });
    // Dialogs, which keep the focus until they are gone.
    observer.observe(document.body, { childList: true });
    root.addEventListener("focusin", remember);
    return () => {
      observer.disconnect();
      root.removeEventListener("focusin", remember);
    };
  }, [rootRef]);
}
