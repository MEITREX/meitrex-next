import {
  BoltRounded,
  FavoriteRounded,
  type SvgIconComponent,
  SpaRounded,
  StarsRounded,
} from "@mui/icons-material";

export type ScoreName = "health" | "fitness" | "growth" | "power";

export const scoreNames: ScoreName[] = ["health", "fitness", "growth", "power"];

export const scoreKinds: Record<
  ScoreName,
  { label: string; colour: string; icon: SvgIconComponent; explanation: string }
> = {
  health: {
    label: "Health",
    colour: "var(--mx-error)",
    icon: FavoriteRounded,
    explanation:
      "How up to date you are. It falls while contents are not done after the date planned for them, and rises when you learn them.",
  },
  fitness: {
    label: "Fitness",
    colour: "var(--mx-primary)",
    icon: BoltRounded,
    explanation:
      "How well you repeat what you have learned. It looks at contents that are due for repetition and at how many of your answers are correct.",
  },
  growth: {
    label: "Growth",
    colour: "var(--mx-success)",
    icon: SpaRounded,
    explanation:
      "Your progress in the whole course, so you know how much is still ahead.",
  },
  power: {
    label: "Power",
    colour: "var(--mx-flashcards)",
    icon: StarsRounded,
    explanation:
      "Combines the other scores. You can use it to compare yourself with others.",
  },
};
