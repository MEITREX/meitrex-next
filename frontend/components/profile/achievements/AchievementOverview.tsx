import type { AchievementOverviewCoursesQuery } from "@/__generated__/AchievementOverviewCoursesQuery.graphql";
import type { AchievementOverviewQuery } from "@/__generated__/AchievementOverviewQuery.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { EmojiEventsOutlined } from "@mui/icons-material";
import {
  MenuItem,
  TextField,
  ToggleButton,
  ToggleButtonGroup,
} from "@mui/material";
import { useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import AchievementCard from "./AchievementCard";
import AchievementPopUp from "./AchievementPopUp";
import type { Achievement } from "./types";

const LATEST = 4;

/**
 * Achievements of a user, the latest first. Of other users the server returns
 * only the completed ones, in courses both are in.
 */
export function AchievementOverview({
  userId,
  isOwn,
}: {
  userId: string;
  isOwn: boolean;
}) {
  const { achievementsByUserId } = useLazyLoadQuery<AchievementOverviewQuery>(
    graphql`
      query AchievementOverviewQuery($userId: UUID!) {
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
    { fetchPolicy: "store-and-network" },
  );
  const [selected, setSelected] = useState<Achievement | null>(null);
  const [isDialogOpen, setDialogOpen] = useState(false);

  const completed = achievementsByUserId
    .filter((achievement) => achievement.completed)
    .sort((a, b) => time(b) - time(a));

  if (achievementsByUserId.length === 0) {
    return (
      <EmptyState title="No achievements yet" icon={<EmojiEventsOutlined />}>
        {isOwn
          ? "Join a course to see what you can achieve in it."
          : "This user has completed none in the courses you share."}
      </EmptyState>
    );
  }

  function open(achievement: Achievement) {
    setSelected(achievement);
    setDialogOpen(true);
  }

  return (
    <>
      {completed.length > 0 && (
        <section className="mb-8">
          <h3 className="mb-3 text-[19px]/6 font-medium">
            Latest achievements
          </h3>
          <AchievementGrid
            achievements={completed.slice(0, LATEST)}
            onOpen={open}
          />
        </section>
      )}
      <CourseAchievements
        achievements={achievementsByUserId}
        hasFilter={isOwn}
        onOpen={open}
      />
      <AchievementPopUp
        open={isDialogOpen}
        onClose={() => setDialogOpen(false)}
        selectedAchievement={selected}
      />
    </>
  );
}

function CourseAchievements({
  achievements,
  hasFilter,
  onOpen,
}: {
  achievements: readonly Achievement[];
  hasFilter: boolean;
  onOpen: (achievement: Achievement) => void;
}) {
  const courseIds = [...new Set(achievements.map(({ courseId }) => courseId))];
  const { coursesByIds } = useLazyLoadQuery<AchievementOverviewCoursesQuery>(
    graphql`
      query AchievementOverviewCoursesQuery($ids: [UUID!]!) {
        coursesByIds(ids: $ids) {
          id
          title
        }
      }
    `,
    { ids: courseIds },
  );
  const [courseId, setCourseId] = useState(courseIds[0]);
  const [filter, setFilter] = useState<"open" | "completed">(
    hasFilter ? "open" : "completed",
  );

  const shown = achievements
    .filter(
      (achievement) =>
        achievement.courseId === courseId &&
        achievement.completed === (filter === "completed"),
    )
    .sort((a, b) => time(b) - time(a));

  return (
    <section>
      <h3 className="mb-3 text-[19px]/6 font-medium">By course</h3>
      <div className="mb-4 flex flex-wrap gap-3">
        <TextField
          select
          size="small"
          label="Course"
          value={courseId}
          onChange={(event) => setCourseId(event.target.value)}
          sx={{ width: 320, maxWidth: "100%" }}
        >
          {courseIds.map((id) => (
            <MenuItem key={id} value={id} sx={{ whiteSpace: "normal" }}>
              {coursesByIds.find((course) => course.id === id)?.title ??
                "Unknown course"}
            </MenuItem>
          ))}
        </TextField>
        {hasFilter && (
          <ToggleButtonGroup
            exclusive
            size="small"
            className="max-wide:[&>button]:min-h-tap"
            value={filter}
            aria-label="Which achievements"
            onChange={(_, value: typeof filter | null) => {
              if (value) setFilter(value);
            }}
          >
            <ToggleButton value="open">Not completed</ToggleButton>
            <ToggleButton value="completed">Completed</ToggleButton>
          </ToggleButtonGroup>
        )}
      </div>
      {shown.length > 0 ? (
        <AchievementGrid achievements={shown} onOpen={onOpen} />
      ) : (
        <EmptyState
          title={
            filter === "completed" ? "None completed yet" : "All completed"
          }
          icon={<EmojiEventsOutlined />}
        />
      )}
    </section>
  );
}

function AchievementGrid({
  achievements,
  onOpen,
}: {
  achievements: readonly Achievement[];
  onOpen: (achievement: Achievement) => void;
}) {
  return (
    <ul className="m-0 grid list-none grid-cols-1 gap-3 p-0 sm:grid-cols-2">
      {achievements.map((achievement) => (
        <li key={achievement.id ?? achievement.courseId + achievement.name}>
          <AchievementCard
            achievement={achievement}
            showProgress={!achievement.completed}
            onClick={() => onOpen(achievement)}
          />
        </li>
      ))}
    </ul>
  );
}

function time({ trackingEndTime }: Achievement) {
  return trackingEndTime ? Date.parse(trackingEndTime) : 0;
}
