import type { LeaveCourseButtonMutation } from "@/__generated__/LeaveCourseButtonMutation.graphql";
import { dataAfterLeaving } from "@/components/courses/shared/dataAfterLeaving";
import { usePublicSettings } from "@/src/publicSettings";
import { errorText } from "@/src/request";
import { ConfirmationDialog } from "@/components/dialogs/ConfirmationDialog";
import { ExitToApp } from "@mui/icons-material";
import { Button } from "@mui/material";
import { useRouter } from "@/src/navigation";
import { useState } from "react";
import toast from "react-hot-toast";
import { graphql, useMutation } from "react-relay";

export function LeaveCourseButton({
  courseId,
  userId,
}: {
  courseId: string;
  userId: string;
}) {
  const router = useRouter();
  const settings = usePublicSettings(courseId);
  const [isAsking, setIsAsking] = useState(false);
  const [leave, isLeaving] = useMutation<LeaveCourseButtonMutation>(graphql`
    mutation LeaveCourseButtonMutation($courseId: UUID!) {
      leaveCourse(courseId: $courseId) {
        courseId
        role
      }
    }
  `);

  function handleLeave() {
    setIsAsking(false);
    leave({
      variables: { courseId },
      // The server keeps the last administrator in the course and says so.
      onError: (error) => {
        toast.error(errorText(error));
      },
      onCompleted: () => router.push("/courses?leftCourse=true"),
      updater(store) {
        const user = store.get(userId);
        const memberships = user?.getLinkedRecords("courseMemberships");
        if (!user || !memberships) return;
        user.setLinkedRecords(
          memberships.filter((x) => x?.getValue("courseId") !== courseId),
          "courseMemberships",
        );
      },
    });
  }

  return (
    <>
      <Button
        color="inherit"
        variant="outlined"
        endIcon={<ExitToApp />}
        loading={isLeaving}
        onClick={() => setIsAsking(true)}
      >
        Leave course
      </Button>
      <ConfirmationDialog
        open={isAsking}
        title="Leave course"
        message={`Do you really want to leave this course? ${dataAfterLeaving(settings, true)}`}
        confirmText="Leave"
        severity="error"
        onConfirm={handleLeave}
        onCancel={() => setIsAsking(false)}
      />
    </>
  );
}
