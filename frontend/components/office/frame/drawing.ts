/** Optional parts of the library that all formats use for drawing. */
import { chartEx } from "@silurus/ooxml/chart-ex";
import { math } from "@silurus/ooxml/math";
import { threeD } from "@silurus/ooxml/three-d";
import { tiff } from "@silurus/ooxml/tiff";

/** `math` loads its engine (4 MB) only for files that contain formulas. */
export const drawing = { chartEx, math, threeD, tiff };
