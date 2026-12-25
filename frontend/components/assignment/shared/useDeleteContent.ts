import { useDeleteContentMutation } from "@/__generated__/useDeleteContentMutation.graphql";
import { updaterSetDelete } from "@/src/relay-helpers/common";
import { useConfirmation } from "@/src/useConfirmation";
import { useRouter } from "@/src/navigation";
import { graphql } from "react-relay";
import toast from "react-hot-toast";
import { toRequestError, useRequest } from "@/src/request";

/** Asks, deletes a content with everything in it, and returns to the course. */
export function useDeleteContent(courseId: string, contentId: string) {
  const router = useRouter();
  const confirm = useConfirmation();
  const [run, isDeleting] = useRequest<useDeleteContentMutation>(graphql`
    mutation useDeleteContentMutation($id: UUID!) {
      mutateContent(contentId: $id) {
        deleteContent
      }
    }
  `);

  async function deleteContent(question: { title: string; message: string }) {
    if (!(await confirm({ confirmText: "Delete", ...question }))) return;
    try {
      await run({ id: contentId }, updaterSetDelete(courseId));
      router.push(`/courses/${courseId}`);
    } catch (error) {
      toast.error(toRequestError(error).message);
    }
  }

  return [deleteContent, isDeleting] as const;
}
