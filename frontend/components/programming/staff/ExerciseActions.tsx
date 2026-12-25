import type { ExerciseActionsDeleteMutation } from "@/__generated__/ExerciseActionsDeleteMutation.graphql";
import { useConfirmation } from "@/src/useConfirmation";
import { DeleteOutlined, EditOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import { Link, useRouter } from "@/src/navigation";
import toast from "react-hot-toast";
import { graphql, useMutation } from "react-relay";
import { errorText } from "@/src/request";
import { removeContentFromChapter } from "../store";

/** Edit and delete, for administrators of the course. */
export function ExerciseActions({
  courseId,
  chapterId,
  assessmentId,
}: {
  courseId: string;
  chapterId: string;
  assessmentId: string;
}) {
  const router = useRouter();
  const confirm = useConfirmation();
  const [deleteExercise, isDeleting] =
    useMutation<ExerciseActionsDeleteMutation>(graphql`
      mutation ExerciseActionsDeleteMutation($id: UUID!) {
        mutateContent(contentId: $id) {
          deleteContent
        }
      }
    `);

  async function onDelete() {
    const isSure = await confirm({
      title: "Delete exercise",
      confirmText: "Delete",
      severity: "error",
      message:
        "This deletes the exercise, the repositories of all students, and their results. It can't be undone.",
    });
    if (!isSure) return;
    deleteExercise({
      variables: { id: assessmentId },
      updater: (store) =>
        removeContentFromChapter(store, chapterId, assessmentId),
      onCompleted: () => router.push(`/courses/${courseId}`),
      onError: (error) => void toast.error(errorText(error)),
    });
  }

  return (
    <>
      <Button
        component={Link}
        href={`/courses/${courseId}/programming/${assessmentId}/edit`}
        variant="outlined"
        color="inherit"
        startIcon={<EditOutlined />}
      >
        Edit
      </Button>
      <Button
        color="error"
        startIcon={<DeleteOutlined />}
        loading={isDeleting}
        onClick={onDelete}
      >
        Delete
      </Button>
    </>
  );
}
