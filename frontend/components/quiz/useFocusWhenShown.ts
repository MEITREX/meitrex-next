import { useEffect, useRef } from "react";

/**
 * Puts the keyboard focus on something that has replaced the button which
 * showed it. Does nothing if the user is somewhere else by now.
 */
export function useFocusWhenShown<T extends HTMLElement>(isShown: boolean) {
  const ref = useRef<T>(null);
  const wasShown = useRef(isShown);
  useEffect(() => {
    if (
      isShown &&
      !wasShown.current &&
      document.activeElement === document.body
    ) {
      ref.current?.focus();
    }
    wasShown.current = isShown;
  }, [isShown]);
  return ref;
}
