import { toRequestError } from "@/src/request";
import { useConfirmation } from "@/src/useConfirmation";
import toast from "react-hot-toast";
import type { StoredFile } from "./FileViewer";
import type { UploadTarget } from "./uploadFile";

/** Asks, deletes a file, and loads the list again. */
export function useDeleteFile(
  target: UploadTarget,
  onDeleted: () => Promise<void>,
) {
  const confirm = useConfirmation();

  return async ({ id, name }: StoredFile) => {
    const isSure = await confirm({
      title: "Delete this file?",
      message: `"${name}" will be deleted. This can't be undone.`,
      confirmText: "Delete",
      severity: "error",
    });
    if (!isSure) return;
    try {
      await target.remove(id);
    } catch (error) {
      toast.error(toRequestError(error).message);
    }
    await onDeleted();
  };
}
