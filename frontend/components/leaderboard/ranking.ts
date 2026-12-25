export type RankedUser = {
  rank: number;
  /** Place in the list from 0; unlike the rank it is different for everybody. */
  index: number;
  userId: string;
  name: string;
  /** There is no profile to open. */
  isDeleted?: boolean;
  score: number;
};

type Entry = Omit<RankedUser, "rank" | "index">;

type LeaderboardScores =
  | readonly {
      readonly score: number | null | undefined;
      readonly user:
        | {
            readonly refUserID: string | null | undefined;
            readonly name: string | null | undefined;
          }
        | null
        | undefined;
    }[]
  | null
  | undefined;

/** Best score first; users with the same score share a rank. */
export function rank(entries: Entry[]): RankedUser[] {
  const sorted = entries.toSorted((a, b) => b.score - a.score);
  let current = 0;
  return sorted.map((entry, index) => {
    if (index === 0 || entry.score < sorted[index - 1].score) {
      current = index + 1;
    }
    return { ...entry, index, rank: current };
  });
}

export function rankLeaderboard(scores: LeaderboardScores): RankedUser[] {
  return rank(
    (scores ?? []).flatMap(({ score, user }) =>
      user?.refUserID
        ? [
            {
              userId: user.refUserID,
              name: user.name || "Unknown user",
              score: score ?? 0,
            },
          ]
        : [],
    ),
  );
}

/** The best three, and the user with the neighbours above and below. */
export function excerpt(ranking: RankedUser[], userId: string): RankedUser[] {
  const position = ranking.findIndex((entry) => entry.userId === userId);
  return ranking.filter(
    (_, index) =>
      index < 3 || (position >= 0 && Math.abs(index - position) <= 1),
  );
}
