import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { usePublicSettings } from "@/src/publicSettings";
import { NavTabs } from "@/components/ui/NavTabs";

export function StudentCourseNavigation({ courseId }: { courseId: string }) {
  const { leaderboards, rewardScores, scoreboard } = useFeatures(courseId);
  const { isOn } = usePublicSettings(courseId);
  const base = `/courses/${courseId}`;

  return (
    <NavTabs
      label="Course"
      tabs={[
        { label: "Overview", href: base },
        { label: "Chapters", href: `${base}/chapters` },
        { label: "Learning progress", href: `${base}/progress` },
        { label: "Skills", href: `${base}/skills` },
        ...(isOn("media.forum.enabled")
          ? [{ label: "Forum", href: `${base}/forum` }]
          : []),
        ...(leaderboards
          ? [{ label: "Leaderboard", href: `${base}/leaderboard` }]
          : []),
        ...(scoreboard
          ? [{ label: "Scoreboard", href: `${base}/scoreboard` }]
          : []),
        ...(rewardScores
          ? [{ label: "Statistics", href: `${base}/statistics` }]
          : []),
      ]}
    />
  );
}
