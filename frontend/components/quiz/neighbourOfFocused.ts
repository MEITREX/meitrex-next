/**
 * The list entry next to the one that has the focus. It gets the focus when
 * that one is deleted, so that keyboard users stay at their place.
 */
export function neighbourOfFocused(): HTMLElement | null {
  const entry = document.activeElement?.closest("li");
  const neighbour = entry?.nextElementSibling ?? entry?.previousElementSibling;
  return neighbour instanceof HTMLElement ? neighbour : null;
}
