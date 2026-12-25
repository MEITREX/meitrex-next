import type { ScoreStatisticsQuery$data } from "@/__generated__/ScoreStatisticsQuery.graphql";
import dayjs from "dayjs";
import { sortBy } from "lodash-es";
import {
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";
import { type ScoreName, scoreKinds, scoreNames } from "./scores";

export type Scores =
  ScoreStatisticsQuery$data["coursesByIds"][number]["rewardScores"];

type Point = { date: number } & Partial<Record<ScoreName, number>>;

/**
 * Health, fitness and growth are percentages. Power is points without a limit
 * and has a scale of its own on the right.
 */
export function ScoreChart({
  scores,
  selected,
}: {
  scores: Scores;
  selected: ScoreName[];
}) {
  const tick = { fill: "var(--mx-fg-muted)", fontSize: 13 };
  return (
    <div className="h-72 sm:h-96">
      <ResponsiveContainer width="100%" height="100%">
        <LineChart data={dailyValues(scores)} accessibilityLayer>
          <CartesianGrid stroke="var(--mx-line)" vertical={false} />
          <XAxis
            dataKey="date"
            type="number"
            scale="time"
            domain={["dataMin", "dataMax"]}
            tickFormatter={(date) => dayjs(date).format("D MMM")}
            tick={tick}
            stroke="var(--mx-line-strong)"
            minTickGap={24}
          />
          <YAxis
            yAxisId="percent"
            domain={[0, 100]}
            width={36}
            tick={tick}
            stroke="var(--mx-line-strong)"
          />
          <YAxis
            yAxisId="points"
            orientation="right"
            hide={!selected.includes("power")}
            width={44}
            tick={{ ...tick, fill: scoreKinds.power.colour }}
            stroke="var(--mx-line-strong)"
          />
          <Tooltip
            labelFormatter={(date) => dayjs(Number(date)).format("D MMMM YYYY")}
            contentStyle={{
              background: "var(--mx-surface)",
              border: "1px solid var(--mx-line-strong)",
              borderRadius: "var(--mx-radius-box)",
              color: "var(--mx-fg)",
            }}
          />
          {scoreNames
            .filter((name) => selected.includes(name))
            .map((name) => (
              <Line
                key={name}
                yAxisId={name === "power" ? "points" : "percent"}
                unit={name === "power" ? undefined : "%"}
                type="stepAfter"
                dataKey={name}
                name={scoreKinds[name].label}
                stroke={scoreKinds[name].colour}
                strokeWidth={2}
                dot={false}
                isAnimationActive={false}
              />
            ))}
        </LineChart>
      </ResponsiveContainer>
    </div>
  );
}

/** One point for every day with a change, with the last value of all scores. */
function dailyValues(scores: Scores): Point[] {
  // The log has growth in points, of which the course has a certain number.
  const { value, percentage } = scores.growth;
  const growthFactor = value > 0 ? (percentage * 100) / value : 0;
  const changes = sortBy(
    scoreNames.flatMap((name) =>
      scores[name].log.map(({ date, newValue }) => ({
        name,
        newValue:
          name === "growth" ? Math.round(newValue * growthFactor) : newValue,
        time: new Date(date).getTime(),
      })),
    ),
    ({ time }) => time,
  );
  const points: Point[] = [];
  for (const { name, newValue, time } of changes) {
    const date = dayjs(time).startOf("day").valueOf();
    const last = points.at(-1);
    if (last?.date === date) last[name] = newValue;
    else points.push({ ...last, date, [name]: newValue });
  }
  return points;
}
