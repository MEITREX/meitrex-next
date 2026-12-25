import type { PlayerType } from "@/__generated__/SurveyDialogEvaluateMutation.graphql";
import { LinearProgress } from "@mui/material";
import { useId } from "react";

const types: Record<
  Exclude<PlayerType, "%future added value">,
  { name: string; description: string }
> = {
  PHILANTHROPIST: {
    name: "Philanthropist",
    description: "Enjoys helping others and sharing knowledge.",
  },
  SOCIALISER: {
    name: "Socialiser",
    description: "Enjoys good company and working as a team.",
  },
  ACHIEVER: {
    name: "Achiever",
    description: "Enjoys a challenge and getting better at something.",
  },
  PLAYER: {
    name: "Player",
    description: "Enjoys collecting points and rewards.",
  },
  FREE_SPIRIT: {
    name: "Free spirit",
    description: "Enjoys exploring and going their own way.",
  },
  DISRUPTOR: {
    name: "Disruptor",
    description: "Enjoys questioning things and changing them.",
  },
};

export type Score = { readonly type: PlayerType; readonly value: number };

export const RESULT_EXPLANATION =
  "This is your mix, each type from 0 to 100. The types do not exclude each other, and none is better than another. Quests and widgets follow your mix and the feedback you give.";

/** How strong each player type is, the strongest first. */
export function SurveyResult({ scores }: { scores: readonly Score[] }) {
  const id = useId();
  const shown = scores
    .flatMap(({ type, value }) =>
      type === "%future added value"
        ? []
        : [{ type, value: Math.round(value), ...types[type] }],
    )
    .sort((a, b) => b.value - a.value);

  return (
    <ul className="m-0 flex list-none flex-col gap-4 p-0">
      {shown.map(({ type, value, name, description }) => (
        <li key={type}>
          <div className="flex justify-between gap-3 font-medium">
            <span id={`${id}-${type}`}>{name}</span>
            <span className="tabular-nums">{value}</span>
          </div>
          <LinearProgress
            variant="determinate"
            aria-labelledby={`${id}-${type}`}
            value={value}
            sx={{ my: 0.5 }}
          />
          <p className="text-sm text-fg-muted">{description}</p>
        </li>
      ))}
    </ul>
  );
}
