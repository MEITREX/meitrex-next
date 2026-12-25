/**
 * One file in one sandboxed frame, see docs/design/office-viewer.md.
 *
 * Ported from "note" by Niklas Krieger and Steffen Becker (MIT).
 */
import {
  FRAME_FAILURES,
  FRAME_READY,
  type Connect,
  type FrameFailure,
  type FrameTheme,
  type OfficeKind,
  type ToFrame,
  type Zoom,
} from "./frame/protocol";

/** Larger files are only offered as a download. */
export const MAX_FILE_BYTES = 100 * 1024 * 1024;

const FRAME_URL = "/office-viewer.html";
/** Until the frame answers, and until the file is drawn after that. */
const START_TIMEOUT = 30_000;
const OPEN_TIMEOUT = 60_000;

// The package does not export its parsers, so they are named by path.
const PARSERS: Record<OfficeKind, string> = {
  docx: new URL(
    "../../node_modules/@silurus/ooxml/dist/docx_parser_bg.wasm",
    import.meta.url,
  ).href,
  pptx: new URL(
    "../../node_modules/@silurus/ooxml/dist/pptx_parser_bg.wasm",
    import.meta.url,
  ).href,
  xlsx: new URL(
    "../../node_modules/@silurus/ooxml/dist/xlsx_parser_bg.wasm",
    import.meta.url,
  ).href,
};

export type Failure = FrameFailure | "network" | "too-large" | "timeout";

export interface SessionOptions {
  container: HTMLElement;
  url: string;
  name: string;
  kind: OfficeKind;
  page: number;
  /** Fraction from 0 to 1; undefined if the size is not known. */
  onProgress(fraction: number | undefined): void;
  onOpened(hiddenSlides: number[]): void;
  onPosition(page: number, count: number, complete: boolean): void;
  onScale(scale: number): void;
  onIncomplete(): void;
  onFailed(reason: Failure): void;
}

export interface Session {
  goTo(page: number): void;
  zoom(to: Zoom): void;
  close(): void;
}

export function openSession(options: SessionOptions): Session {
  const { container, kind } = options;
  const abort = new AbortController();
  const { port1: port, port2: framePort } = new MessageChannel();
  let page = options.page;
  /** The page the file was opened at. */
  let openedAt = page;
  let connected = false;
  let opened = false;
  /** Told only once the file is open, when the frame is on the right page. */
  let position: [number, number, boolean] | undefined;
  let timer = setTimeout(() => fail("unavailable"), START_TIMEOUT);

  const send = (message: ToFrame, transfer: Transferable[] = []) =>
    port.postMessage(message, transfer);

  const frame = document.createElement("iframe");
  // Exactly this. With allow-same-origin beside it, the frame would have the
  // application's origin and could take its own sandbox off.
  frame.setAttribute("sandbox", "allow-scripts");
  frame.referrerPolicy = "no-referrer";
  frame.title = options.name;
  frame.src = FRAME_URL;
  frame.style.cssText =
    "position:absolute;inset:0;width:100%;height:100%;border:0;visibility:hidden";

  const file = Promise.all([
    readFile(options.url, abort.signal, options.onProgress),
    readParser(kind),
  ]);
  file.catch((error) =>
    fail(error instanceof LoadError ? error.reason : "network"),
  );

  function onWindowMessage({ source, data }: MessageEvent<unknown>) {
    if (source !== frame.contentWindow || connected) return;
    if ((data as { type?: unknown } | null)?.type !== FRAME_READY) return;
    connected = true;
    clearTimeout(timer);
    const connect: Connect = { type: "office-connect", kind };
    frame.contentWindow!.postMessage(connect, "*", [framePort]);
    send({ type: "theme", theme: readTheme(container) });
    file.then(
      ([bytes, wasm]) => {
        if (abort.signal.aborted) return;
        timer = setTimeout(() => fail("timeout"), OPEN_TIMEOUT);
        openedAt = page;
        send({ type: "open", bytes, wasm, page }, [bytes, wasm]);
      },
      () => undefined,
    );
  }
  window.addEventListener("message", onWindowMessage);

  // The frame can leave for another address, though the file is all it could
  // take along. Nothing foreign may be shown in its place.
  let loads = 0;
  frame.addEventListener("load", () => {
    if (++loads > 1) fail("unreadable");
  });

  port.onmessage = ({ data }: MessageEvent<unknown>) => {
    const message = (data ?? {}) as Record<string, unknown>;
    switch (message.type) {
      case "opened": {
        if (opened) return;
        opened = true;
        clearTimeout(timer);
        frame.style.visibility = "visible";
        const hidden = Array.isArray(message.hidden) ? message.hidden : [];
        options.onOpened(hidden.filter(isPage).slice(0, 10_000));
        // Another page was asked for while the file was being opened.
        if (page !== openedAt) send({ type: "page", page });
        else if (position) options.onPosition(...position);
        return;
      }
      case "position":
        if (!isPage(message.page) || !isPage(message.count)) return;
        position = [
          Math.min(message.page, message.count),
          message.count,
          message.complete === true,
        ];
        if (opened) options.onPosition(...position);
        return;
      case "scale":
        if (typeof message.scale === "number" && message.scale > 0)
          options.onScale(message.scale);
        return;
      case "incomplete":
        return options.onIncomplete();
      case "failed":
        return fail(
          FRAME_FAILURES.find((reason) => reason === message.reason) ??
            "unreadable",
        );
    }
  };

  const themeObserver = new MutationObserver(() =>
    send({ type: "theme", theme: readTheme(container) }),
  );
  themeObserver.observe(document.documentElement, {
    attributeFilter: ["data-theme"],
  });

  function close() {
    abort.abort();
    clearTimeout(timer);
    themeObserver.disconnect();
    window.removeEventListener("message", onWindowMessage);
    port.close();
    frame.remove();
  }

  function fail(reason: Failure) {
    if (abort.signal.aborted) return;
    close();
    options.onFailed(reason);
  }

  container.append(frame);

  return {
    goTo(next) {
      page = next;
      if (opened) send({ type: "page", page });
    },
    zoom: (to) => send({ type: "zoom", to }),
    close,
  };
}

class LoadError extends Error {
  constructor(readonly reason: Failure) {
    super(reason);
  }
}

async function readFile(
  url: string,
  signal: AbortSignal,
  onProgress: SessionOptions["onProgress"],
): Promise<ArrayBuffer> {
  const response = await fetch(url, { signal, referrerPolicy: "no-referrer" });
  if (!response.ok || !response.body) throw new LoadError("network");
  const size = Number(response.headers.get("Content-Length")) || undefined;
  if (size && size > MAX_FILE_BYTES) throw new LoadError("too-large");

  const chunks: Uint8Array<ArrayBuffer>[] = [];
  const reader = response.body.getReader();
  let read = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    chunks.push(value);
    read += value.length;
    if (read > MAX_FILE_BYTES) {
      void reader.cancel();
      throw new LoadError("too-large");
    }
    onProgress(size && Math.min(1, read / size));
  }
  return new Blob(chunks).arrayBuffer();
}

const parsers = new Map<OfficeKind, Promise<ArrayBuffer>>();

/** Loaded once and copied for every frame, because the frame takes it away. */
async function readParser(kind: OfficeKind): Promise<ArrayBuffer> {
  let parser = parsers.get(kind);
  if (!parser) {
    parser = fetch(PARSERS[kind]).then(async (response) => {
      const bytes = response.ok ? await response.arrayBuffer() : undefined;
      // A web server for a single-page app may answer with index.html instead.
      if (!bytes || new DataView(bytes).getUint32(0) !== 0x0061736d)
        throw new LoadError("unavailable");
      return bytes;
    });
    parser.catch(() => parsers.delete(kind));
    parsers.set(kind, parser);
  }
  return (
    await parser.catch(() => {
      throw new LoadError("unavailable");
    })
  ).slice(0);
}

function readTheme(element: HTMLElement): FrameTheme {
  const style = getComputedStyle(element);
  const token = (name: string) => style.getPropertyValue(`--mx-${name}`).trim();
  return {
    dark: document.documentElement.dataset.theme === "dark",
    desk: token("canvas"),
    surface: token("surface"),
    muted: token("surface-muted"),
    text: token("fg"),
    textMuted: token("fg-muted"),
    line: token("line-strong"),
    accent: token("focus"),
  };
}

function isPage(value: unknown): value is number {
  return Number.isInteger(value) && (value as number) > 0;
}
