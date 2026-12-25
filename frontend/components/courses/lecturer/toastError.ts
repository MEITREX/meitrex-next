import { toRequestError } from "@/src/request";
import toast from "react-hot-toast";

/** For actions from menus, which have no place of their own for an error. */
export function toastError(error: unknown) {
  toast.error(toRequestError(error).message);
}
