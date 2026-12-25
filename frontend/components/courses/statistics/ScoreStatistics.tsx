import type { ScoreStatisticsQuery } from "@/__generated__/ScoreStatisticsQuery.graphql";
import { Card } from "@/components/ui/Card";
import { EmptyState } from "@/components/ui/EmptyState";
import { useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { ScoreChart } from "./ScoreChart";
import { ScoreFilter } from "./ScoreFilter";
import { ScoreHistory } from "./ScoreHistory";
import { scoreKinds, scoreNames } from "./scores";

graphql`
  fragment ScoreStatisticsScore on RewardScore {
    value
    percentage
    log {
      date
      newValue
      difference
      reason
      associatedContents {
        id
        ...ContentLinkFragment
      }
    }
  }
`;

/** The reward scores of the student, their course and what changed them. */
export function ScoreStatistics({ courseId }: { courseId: string }) {
  const { coursesByIds } = useLazyLoadQuery<ScoreStatisticsQuery>(
    graphql`
      query ScoreStatisticsQuery($courseId: UUID!) {
        coursesByIds(ids: [$courseId]) {
          id
          rewardScores {
            health {
              ...ScoreStatisticsScore @relay(mask: false)
            }
            fitness {
              ...ScoreStatisticsScore @relay(mask: false)
            }
            growth {
              ...ScoreStatisticsScore @relay(mask: false)
            }
            power {
              ...ScoreStatisticsScore @relay(mask: false)
            }
          }
        }
      }
    `,
    { courseId },
    { fetchPolicy: "store-and-network" },
  );
  const scores = coursesByIds[0].rewardScores;
  const [selected, setSelected] = useState(scoreNames);

  return (
    <div className="flex flex-col gap-8">
      <section>
        <h2 className="mb-3 text-[19px]/6 font-medium">Your scores</h2>
        <ul className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
          {scoreNames.map((name) => {
            const { label, colour, icon: Icon, explanation } = scoreKinds[name];
            const { value, percentage } = scores[name];
            return (
              <Card as="li" key={name}>
                <div className="flex items-center gap-2">
                  <Icon sx={{ color: colour }} />
                  <h3 className="grow font-medium">{label}</h3>
                  <span className="text-[19px]/6 font-bold">
                    {name === "power"
                      ? value
                      : `${Math.round(name === "growth" ? percentage * 100 : value)}%`}
                  </span>
                </div>
                <p className="mt-1.5 text-sm/5 text-fg-muted">{explanation}</p>
              </Card>
            );
          })}
        </ul>
      </section>
      {scoreNames.every((name) => scores[name].log.length === 0) ? (
        <EmptyState title="No changes yet">
          The course of your scores appears here once you have worked on
          contents.
        </EmptyState>
      ) : (
        <>
          <ScoreFilter selected={selected} onChange={setSelected} />
          <section>
            <h2 className="mb-3 text-[19px]/6 font-medium">Development</h2>
            <ScoreChart scores={scores} selected={selected} />
          </section>
          <section>
            <h2 className="mb-3 text-[19px]/6 font-medium">History</h2>
            <ScoreHistory
              // starts again at the top after a change of the filter
              key={selected.join()}
              courseId={courseId}
              scores={scores}
              selected={selected}
            />
          </section>
        </>
      )}
    </div>
  );
}
