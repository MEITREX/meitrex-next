/**
 * The page inside the sandbox of the Office viewer, see docs/design/office-viewer.md.
 *
 * Runs with an opaque origin and a policy without any network; the MessagePort
 * to the component is the only way out. Nothing in this folder may import from
 * the application.
 *
 * Ported from "note" by Niklas Krieger and Steffen Becker (MIT).
 */
import "./classicWorkers";
import "./fonts";
import type { OpenViewer, Opening } from "./opening";
import {
  FRAME_READY,
  type Connect,
  type FrameFailure,
  type FrameTheme,
  type FromFrame,
  type OfficeKind,
  type ToFrame,
} from "./protocol";

type Open = (opening: Opening) => Promise<OpenViewer>;

/** Only the renderer that is needed gets loaded. */
const FORMATS: Record<OfficeKind, () => Promise<{ open: Open }>> = {
  docx: () => import("./docx"),
  pptx: () => import("./pptx"),
  xlsx: () => import("./xlsx"),
};

const MiB = 1024 * 1024;

/** The frame may freeze the tab it is in, so archives must not grow much. */
const RESOURCE_LIMITS = {
  maxArchiveEntryBytes: 64 * MiB,
  maxTotalInflatedBytes: 256 * MiB,
  maxArchiveEntries: 4096,
};

if (window.parent !== window) {
  window.addEventListener("message", connect);
  window.parent.postMessage({ type: FRAME_READY }, "*");
}

function connect({ source, data, ports }: MessageEvent<Connect | null>) {
  if (source !== window.parent || data?.type !== "office-connect") return;
  const port = ports[0];
  if (!port || !Object.hasOwn(FORMATS, data.kind)) return;
  window.removeEventListener("message", connect);
  addStyle();
  serve(port, FORMATS[data.kind]());
}

function serve(port: MessagePort, format: Promise<{ open: Open }>) {
  const say = (message: FromFrame) => port.postMessage(message);
  // Handled in openFile, which may only start later.
  format.catch(() => undefined);

  let viewer: OpenViewer | undefined;
  let started = false;
  let incomplete = false;

  port.onmessage = ({ data }: MessageEvent<ToFrame>) => {
    if (data.type === "page") viewer?.goTo(data.page);
    else if (data.type === "zoom") viewer?.zoom(data.to);
    else if (data.type === "theme") applyTheme(data.theme);
    else if (data.type === "open" && !started) {
      started = true;
      void openFile(data);
    }
  };

  async function openFile(file: Extract<ToFrame, { type: "open" }>) {
    let open: Open;
    try {
      ({ open } = await format);
    } catch {
      return say({ type: "failed", reason: "unavailable" });
    }
    try {
      viewer = await open({
        host: document.getElementById("document")!,
        bytes: file.bytes,
        load: {
          wasmUrl: dataUrl(file.wasm),
          // Answered by fonts.ts; the policy lets no request to Google out.
          useGoogleFonts: true,
          resourceLimits: RESOURCE_LIMITS,
        },
        onError() {
          if (!incomplete) say({ type: "incomplete" });
          incomplete = true;
        },
        onScale: (scale) => say({ type: "scale", scale }),
        onPosition: (page, count, complete) =>
          say({ type: "position", page, count, complete }),
      });
      if (file.page > 1) viewer.goTo(file.page);
      document.addEventListener("keydown", zoomWithKeys);
      say({ type: "opened", hidden: viewer.hidden ?? [] });
    } catch (error) {
      say({ type: "failed", reason: reasonOf(error) });
    }
  }

  function zoomWithKeys(event: KeyboardEvent) {
    if (!(event.ctrlKey || event.metaKey) || event.altKey) return;
    const to = ({ "+": "in", "=": "in", "-": "out", "0": "width" } as const)[
      event.key
    ];
    if (!to) return;
    event.preventDefault();
    viewer?.zoom(to);
  }
}

function addStyle() {
  const style = document.createElement("style");
  // touch-action: a pinch zooms the document, never the application around it.
  style.textContent = `
    html, body {
      margin: 0; height: 100%; overflow: hidden; background: var(--desk);
      touch-action: pan-x pan-y;
    }
    #document { position: absolute; inset: 0; overflow: hidden; }
    * { scrollbar-width: thin; }
    :focus-visible { outline: 2px solid var(--accent); outline-offset: -2px; }
  `;
  document.head.append(style);
}

function applyTheme(theme: FrameTheme) {
  const { style } = document.documentElement;
  style.colorScheme = theme.dark ? "dark" : "light";
  style.setProperty("--desk", theme.desk);
  style.setProperty("--accent", theme.accent);
  // The sheet tabs and headers of the workbook viewer.
  const chrome = {
    background: theme.muted,
    surface: theme.surface,
    "surface-muted": theme.muted,
    text: theme.text,
    "text-muted": theme.textMuted,
    border: theme.line,
    accent: theme.accent,
  };
  for (const [name, value] of Object.entries(chrome))
    style.setProperty(`--ooxml-xlsx-chrome-${name}`, value);
}

/** The library decodes a data: URL itself, so nothing has to be fetched. */
function dataUrl(bytes: ArrayBuffer): string {
  const view = new Uint8Array(bytes);
  let binary = "";
  // In slices, because every byte is an argument here.
  for (let at = 0; at < view.length; at += 0x8000)
    binary += String.fromCharCode(...view.subarray(at, at + 0x8000));
  return `data:application/wasm;base64,${btoa(binary)}`;
}

/** By error code only: the library's messages can quote the file. */
function reasonOf(error: unknown): FrameFailure {
  switch ((error as { code?: unknown } | null)?.code) {
    case "encrypted":
    case "invalid-password":
    case "unsupported-encryption":
      return "password";
    case "legacy-binary-format":
      return "legacy";
    case "not-ooxml":
      return "not-office";
    case "ooxml-resource-limit":
    case "ooxml-decoded-image-limit":
      return "limit";
    default:
      return "unreadable";
  }
}
