/**
 * What the viewer component and the sandboxed frame say to each other. See
 * docs/design/office-viewer.md.
 *
 * The frame posts `FRAME_READY` to the page around it and gets a `Connect` with
 * a MessagePort back. Everything else goes over that port, because the frame's
 * origin is "null" and window messages cannot be addressed to it.
 */

export type OfficeKind = "docx" | "pptx" | "xlsx";

export const FRAME_READY = "office-ready";

export interface Connect {
  type: "office-connect";
  kind: OfficeKind;
}

export type ToFrame =
  | {
      type: "open";
      bytes: ArrayBuffer;
      /** The parser of the format; the frame cannot fetch it itself. */
      wasm: ArrayBuffer;
      page: number;
    }
  | { type: "page"; page: number }
  | { type: "zoom"; to: Zoom }
  | { type: "theme"; theme: FrameTheme };

export type Zoom = "in" | "out" | "width";

/** The frame cannot see the design tokens, so it is told the colours. */
export interface FrameTheme {
  dark: boolean;
  desk: string;
  surface: string;
  muted: string;
  text: string;
  textMuted: string;
  line: string;
  accent: string;
}

/** Everything the frame says is untrusted: a hostile file may be speaking. */
export type FromFrame =
  /** `hidden` has the 1-based numbers of hidden slides. */
  | { type: "opened"; hidden: number[] }
  | { type: "position"; page: number; count: number; complete: boolean }
  | { type: "scale"; scale: number }
  | { type: "incomplete" }
  | { type: "failed"; reason: FrameFailure };

export const FRAME_FAILURES = [
  "unavailable",
  "password",
  "legacy",
  "not-office",
  "limit",
  "unreadable",
] as const;

export type FrameFailure = (typeof FRAME_FAILURES)[number];
