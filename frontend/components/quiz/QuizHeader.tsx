import { QuizHeaderDeleteQuizMutation } from "@/__generated__/QuizHeaderDeleteQuizMutation.graphql";
import { QuizHeaderFragment$key } from "@/__generated__/QuizHeaderFragment.graphql";
import { updaterSetDelete } from "@/src/relay-helpers/common";
import { useConfirmation } from "@/src/useConfirmation";
import { DeleteOutlined, EditOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import { useParams, useRouter } from "@/src/navigation";
import { graphql, useFragment, useMutation } from "react-relay";
import { ContentTags } from "../ContentTags";
import { PageHeader } from "../ui/PageHeader";

export function QuizHeader({
  content,
  onEdit,
  onError,
}: {
  content: QuizHeaderFragment$key;
  onEdit: () => void;
  onError: (error: unknown) => void;
}) {
  const { courseId, quizId } = useParams<{
    courseId: string;
    quizId: string;
  }>();
  const router = useRouter();
  const confirm = useConfirmation();

  const { metadata } = useFragment(
    graphql`
      fragment QuizHeaderFragment on Content {
        metadata {
          name
          ...ContentTags
        }
      }
    `,
    content,
  );
  const [deleteQuiz, isDeleting] = useMutation<QuizHeaderDeleteQuizMutation>(
    graphql`
      mutation QuizHeaderDeleteQuizMutation($id: UUID!) {
        mutateContent(contentId: $id) {
          deleteContent
        }
      }
    `,
  );

  async function handleDelete() {
    const isConfirmed = await confirm({
      title: "Delete this quiz?",
      message:
        "The quiz is deleted with all its questions. This cannot be undone.",
      confirmText: "Delete",
      severity: "error",
    });
    if (!isConfirmed) return;
    deleteQuiz({
      variables: { id: quizId },
      onCompleted: () => router.push(`/courses/${courseId}`),
      onError,
      updater: updaterSetDelete(courseId),
    });
  }

  return (
    <>
      <PageHeader
        title={metadata.name}
        subtitle="Quiz"
        back={{ href: `/courses/${courseId}`, label: "Course" }}
        actions={
          <>
            <Button
              variant="outlined"
              startIcon={<EditOutlined />}
              onClick={onEdit}
            >
              Edit quiz
            </Button>
            <Button
              color="error"
              startIcon={<DeleteOutlined />}
              loading={isDeleting}
              loadingPosition="start"
              onClick={handleDelete}
            >
              Delete quiz
            </Button>
          </>
        }
      />
      <ContentTags metadata={metadata} />
    </>
  );
}
