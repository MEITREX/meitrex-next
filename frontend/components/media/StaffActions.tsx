import type { StaffActionsDeleteMutation } from "@/__generated__/StaffActionsDeleteMutation.graphql";
import type { StaffActionsQuery } from "@/__generated__/StaffActionsQuery.graphql";
import { MediaContentModal } from "@/components/MediaContentModal";
import { useConfirmation } from "@/src/useConfirmation";
import { DeleteOutlined, EditOutlined } from "@mui/icons-material";
import { Button, CircularProgress } from "@mui/material";
import { useRouter } from "@/src/navigation";
import { Suspense, useState, useTransition } from "react";
import toast from "react-hot-toast";
import { graphql, useLazyLoadQuery } from "react-relay";
import { toRequestError, useRequest } from "@/src/request";

/** Edit and delete a media content. */
export function StaffActions({
  contentId,
  courseId,
  onSaved,
}: {
  contentId: string;
  courseId: string;
  onSaved: () => void;
}) {
  const router = useRouter();
  const confirm = useConfirmation();
  const [isEditing, setEditing] = useState(false);
  // While the list of files loads, the page stays as it is.
  const [isOpening, startOpening] = useTransition();
  const [deleteContent, isDeleting] = useRequest<StaffActionsDeleteMutation>(
    graphql`
      mutation StaffActionsDeleteMutation($id: UUID!) {
        mutateContent(contentId: $id) {
          deleteContent
        }
      }
    `,
  );

  async function handleDelete() {
    const isSure = await confirm({
      title: "Delete content",
      confirmText: "Delete",
      severity: "error",
      message:
        "Delete this content with the progress of all students? Its files stay in your library. This can't be undone.",
    });
    if (!isSure) return;
    try {
      await deleteContent({ id: contentId }, (store) =>
        store.get(contentId)?.invalidateRecord(),
      );
      router.push(`/courses/${courseId}`);
    } catch (error) {
      toast.error(toRequestError(error).message);
    }
  }

  return (
    <>
      <Button
        variant="outlined"
        startIcon={
          isOpening ? (
            <CircularProgress size={18} aria-hidden />
          ) : (
            <EditOutlined />
          )
        }
        disabled={isOpening}
        onClick={() => startOpening(() => setEditing(true))}
      >
        Edit
      </Button>
      <Button
        variant="outlined"
        color="error"
        startIcon={<DeleteOutlined />}
        disabled={isDeleting}
        onClick={handleDelete}
      >
        Delete
      </Button>
      {/* Without it the whole page, viewer included, is hidden and shown again
          when Relay loads the list a second time. */}
      <Suspense fallback={null}>
        {isEditing && (
          <EditDialog
            contentId={contentId}
            courseId={courseId}
            onSaved={onSaved}
            onClose={() => setEditing(false)}
          />
        )}
      </Suspense>
    </>
  );
}

function EditDialog({
  contentId,
  courseId,
  onSaved,
  onClose,
}: {
  contentId: string;
  courseId: string;
  onSaved: () => void;
  onClose: () => void;
}) {
  const query = useLazyLoadQuery<StaffActionsQuery>(
    graphql`
      query StaffActionsQuery($contentId: UUID!, $courseId: UUID!) {
        contentsByIds(ids: [$contentId]) {
          id
          ...MediaContentModal @alias(as: "media")
        }
        ...MediaRecordSelector
      }
    `,
    { contentId, courseId },
    { fetchPolicy: "network-only" },
  );
  const media = query.contentsByIds.at(0)?.media;
  if (!media) return null;

  return (
    <MediaContentModal
      isOpen
      onClose={onClose}
      onSaved={onSaved}
      _existingMediaContent={media}
      _mediaRecords={query}
    />
  );
}
