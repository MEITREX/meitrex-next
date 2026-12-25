import type { AchievementPopUpCourseQuery } from "@/__generated__/AchievementPopUpCourseQuery.graphql";
import { AppDialog } from "@/components/ui/AppDialog";
import { Button } from "@mui/material";
import dayjs from "dayjs";
import { Suspense } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { AchievementPicture } from "./AchievementPicture";
import type { Achievement } from "./types";

export default function AchievementPopUp({
  open,
  onClose,
  selectedAchievement,
}: {
  open: boolean;
  onClose: () => void;
  selectedAchievement: Achievement | null;
}) {
  if (!selectedAchievement) return null;
  const { name, description, completed, trackingEndTime, courseId } =
    selectedAchievement;

  return (
    <AppDialog
      open={open}
      compact
      size="xs"
      title={name}
      onClose={onClose}
      actions={<Button onClick={onClose}>Close</Button>}
    >
      <div className="flex flex-col items-center gap-3 text-center">
        <AchievementPicture name={name} completed={completed} size={200} />
        <p className="wrap-anywhere">{description}</p>
        <div className="text-sm text-fg-muted">
          <p>
            {completed && trackingEndTime
              ? `Completed on ${dayjs(trackingEndTime).format("D MMM YYYY, HH:mm")}`
              : "Not completed yet"}
          </p>
          <Suspense fallback={null}>
            <CourseName courseId={courseId} />
          </Suspense>
        </div>
      </div>
    </AppDialog>
  );
}

function CourseName({ courseId }: { courseId: string }) {
  const { coursesByIds } = useLazyLoadQuery<AchievementPopUpCourseQuery>(
    graphql`
      query AchievementPopUpCourseQuery($ids: [UUID!]!) {
        coursesByIds(ids: $ids) {
          id
          title
        }
      }
    `,
    { ids: [courseId] },
  );
  const title = coursesByIds[0]?.title;
  return title ? <p className="wrap-anywhere">Course: {title}</p> : null;
}
