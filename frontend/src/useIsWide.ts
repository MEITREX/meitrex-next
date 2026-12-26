import { useMediaQuery } from "@mui/material";

/** The width from which the sidebar replaces the bottom navigation. */
export const WIDE = "(min-width: 900px)";

/**
 * True from 900px on, where the sidebar replaces the bottom navigation. The
 * same breakpoint is `wide:` in Tailwind and `md` in MUI. Prefer those for
 * styling; use this hook only when the markup itself has to differ.
 */
export function useIsWide() {
  return useMediaQuery(WIDE, { noSsr: true });
}
