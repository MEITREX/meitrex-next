import type { HexadStatement } from "@/__generated__/SurveyDialogEvaluateMutation.graphql";

type StatementId = Exclude<HexadStatement, "%future added value">;
export type Statement = { id: StatementId; text: string };

/**
 * Hexad-12, two statements for each player type. The wording is part of the
 * validated scale and must not be changed:
 * Krath, Altmeyer, Tondello, Nacke (2023), "Hexad-12: Developing and Validating
 * a Short Version of the Gamification User Types Hexad Scale",
 * https://doi.org/10.1145/3544548.3580968
 */
const statements: Record<StatementId, string> = {
  PHILANTHROPIST_1: "It makes me happy if I am able to help others.",
  PHILANTHROPIST_4: "The well-being of others is important to me.",
  SOCIALISER_2: "I like being part of a team.",
  SOCIALISER_4: "I enjoy group activities.",
  ACHIEVER_2: "I like mastering difficult tasks.",
  ACHIEVER_4: "I enjoy emerging victorious out of difficult circumstances.",
  PLAYER_4: "If the reward is sufficient, I will put in the effort.",
  PLAYER_2: "Rewards are a great way to motivate me.",
  FREE_SPIRIT_1: "It is important to me to follow my own path.",
  FREE_SPIRIT_3: "Being independent is important to me.",
  DISRUPTOR_3: "I see myself as a rebel.",
  DISRUPTOR_4: "I dislike following rules.",
};

/** The scale asks for a random order, and for not naming the player types. */
export function shuffledStatements(): Statement[] {
  const result = (Object.keys(statements) as StatementId[]).map((id) => ({
    id,
    text: statements[id],
  }));
  for (let i = result.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [result[i], result[j]] = [result[j], result[i]];
  }
  return result;
}
