import type { ItemStringType } from "./types/Types";

/** The kinds of items, with the last part of their address in shop and inventory. */
export const itemCategories: {
  path: string;
  label: string;
  type: ItemStringType;
}[] = [
  { path: "picture", label: "Pictures", type: "profilePics" },
  { path: "frame", label: "Frames", type: "profilePicFrames" },
  // colour themes and pattern themes
  { path: "background", label: "Backgrounds", type: "colorThemes" },
  { path: "tutor_avatar", label: "Tutors", type: "tutors" },
];
