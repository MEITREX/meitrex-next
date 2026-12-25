import type { LoadOptions } from "@silurus/ooxml/pptx";
import type { Zoom } from "./protocol";

/** What the code of a format gets to open a file. */
export interface Opening {
  /** An empty element that fills the frame. */
  host: HTMLElement;
  bytes: ArrayBuffer;
  /** For the library's `load`. */
  load: LoadOptions;
  /** Something could not be drawn. */
  onError(): void;
  onScale(scale: number): void;
  /** 1-based page, slide or sheet. */
  onPosition(page: number, count: number, complete: boolean): void;
}

export interface OpenViewer {
  goTo(page: number): void;
  zoom(to: Zoom): void;
  hidden?: number[];
}
