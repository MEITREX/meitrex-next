import type { AchievementWidgetOverviewQuery } from "@/__generated__/AchievementWidgetOverviewQuery.graphql";
import AchievementCard from "@/components/profile/achievements/AchievementCard";
import AchievementPopUp from "@/components/profile/achievements/AchievementPopUp";
import type { Achievement } from "@/components/profile/achievements/types";
import WidgetWrapper, {
  WidgetMessage,
  type WidgetProps,
} from "@/components/widgets/common/WidgetWrapper";
import { orderBy, sample } from "lodash-es";
import { useMemo, useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";

export default function AchievementWidgetOverview({
  userId,
  courseId,
  feedback,
}: WidgetProps) {
  const { achievementsByUserId } =
    useLazyLoadQuery<AchievementWidgetOverviewQuery>(
      graphql`
        query AchievementWidgetOverviewQuery($userId: UUID!) {
          achievementsByUserId(userId: $userId) {
            id
            name
            imageUrl
            description
            courseId
            userId
            completed
            requiredCount
            completedCount
            trackingStartTime
            trackingEndTime
          }
        }
      `,
      { userId },
      { fetchPolicy: "network-only" },
    );
  const [selected, setSelected] = useState<Achievement | null>(null);
  const [isOpen, setOpen] = useState(false);

  const highlights = useMemo(
    () =>
      chooseHighlights(
        achievementsByUserId.filter(
          (achievement) => achievement.courseId === courseId,
        ),
      ),
    [achievementsByUserId, courseId],
  );

  return (
    <WidgetWrapper
      title="Achievements"
      linkHref="/profile/achievements"
      linkLabel="Show all"
      feedback={feedback}
    >
      {highlights.length > 0 ? (
        <ul className="flex flex-col gap-3">
          {highlights.map(({ reason, achievement }) => (
            <li key={reason}>
              <h3 className="mb-1 text-[13px] text-fg-muted">{reason}</h3>
              <AchievementCard
                compact
                achievement={achievement}
                showProgress={
                  achievement.completedCount != null && !achievement.completed
                }
                onClick={() => {
                  setSelected(achievement);
                  setOpen(true);
                }}
              />
            </li>
          ))}
        </ul>
      ) : (
        <WidgetMessage>This course has no achievements yet.</WidgetMessage>
      )}
      <AchievementPopUp
        open={isOpen}
        onClose={() => setOpen(false)}
        selectedAchievement={selected}
      />
    </WidgetWrapper>
  );
}

/** Up to four different achievements worth a look. */
function chooseHighlights(achievements: readonly Achievement[]) {
  const time = (date: Achievement["trackingEndTime"]) =>
    new Date(date ?? 0).getTime();

  const lastCompleted = orderBy(
    achievements.filter(({ trackingEndTime }) => trackingEndTime),
    ({ trackingEndTime }) => time(trackingEndTime),
    "desc",
  ).at(0);
  const started = orderBy(
    achievements.filter(
      ({ trackingStartTime, trackingEndTime }) =>
        trackingStartTime && !trackingEndTime,
    ),
    ({ trackingStartTime }) => time(trackingStartTime),
    "desc",
  );
  const lastStarted = started.at(0);
  const firstStarted = started.length > 1 ? started.at(-1) : undefined;
  const chosen = [lastCompleted, lastStarted, firstStarted];
  const other = sample(
    achievements.filter(
      (achievement) => !achievement.completed && !chosen.includes(achievement),
    ),
  );

  return [
    { reason: "Completed last", achievement: lastCompleted },
    { reason: "How about this one?", achievement: other },
    { reason: "Started last", achievement: lastStarted },
    { reason: "Open for the longest time", achievement: firstStarted },
  ].flatMap(({ reason, achievement }) =>
    achievement ? [{ reason, achievement }] : [],
  );
}
