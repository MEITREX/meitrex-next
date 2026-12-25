import type {
  AddMembersDialogMutation,
  AddMembersDialogMutation$data,
} from "@/__generated__/AddMembersDialogMutation.graphql";
import type { UserRoleInCourse } from "@/__generated__/MembersPageQuery.graphql";
import { toRequestError, useRequest } from "@/src/request";
import { usePublicSettings } from "@/src/publicSettings";
import { AppDialog } from "@/components/ui/AppDialog";
import { ContentCopy } from "@mui/icons-material";
import {
  Alert,
  Button,
  LinearProgress,
  MenuItem,
  TextField,
} from "@mui/material";
import { useState } from "react";
import toast from "react-hot-toast";
import { graphql } from "react-relay";
import { AddMembersResult } from "./AddMembersResult";
import { parseEntries } from "./parseEntries";
import { roleNames, roles } from "./roles";

/** The server accepts no more in one call. */
const MAX_ENTRIES = 1000;

export type AddedMembers = AddMembersDialogMutation$data["addCourseMembers"];

/** Adds people by user name, e-mail address or id, also many at once. */
export function AddMembersDialog({
  courseId,
  onAdded,
  onClose,
}: {
  courseId: string;
  /** The members may have changed. */
  onAdded: () => void;
  onClose: () => void;
}) {
  const canJoin = usePublicSettings(courseId).isOn(
    "course.self-enrollment.enabled",
  );
  const [text, setText] = useState("");
  const [role, setRole] = useState<UserRoleInCourse>("STUDENT");
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<AddedMembers | null>(null);
  const [addMembers, isAdding] = useRequest<AddMembersDialogMutation>(graphql`
    mutation AddMembersDialogMutation(
      $courseId: UUID!
      $users: [String!]!
      $role: UserRoleInCourse!
    ) {
      addCourseMembers(courseId: $courseId, users: $users, role: $role) {
        added {
          role
          userId
          user {
            id
            userName
            nickname
          }
        }
        alreadyMembers {
          role
          userId
          user {
            id
            userName
            nickname
          }
        }
        matches {
          entry
          userId
          foundBy
        }
        notFound
        notFoundHint
      }
    }
  `);
  const users = parseEntries(text);
  const isTooLong = users.length > MAX_ENTRIES;

  async function handleAdd() {
    setError(null);
    setResult(null);
    try {
      const { addCourseMembers } = await addMembers({ courseId, users, role });
      setResult(addCourseMembers);
      setText(addCourseMembers.notFound.join("\n"));
      onAdded();
    } catch (cause) {
      const { message, code, isConnectionProblem } = toRequestError(cause);
      if (code === "USER_DIRECTORY_UNAVAILABLE") {
        setError(
          "Users can't be looked up at the moment, so nobody was added. Please try again later.",
        );
      } else if (isConnectionProblem) {
        setError(
          "The connection was lost. Some people may have been added already. You can safely add the same list again.",
        );
        onAdded();
      } else setError(message);
    }
  }

  // The answer names who was added, so it should not get lost.
  const close = () => !isAdding && onClose();

  return (
    <AppDialog
      open
      title="Add members"
      onClose={close}
      actions={
        <>
          <Button color="inherit" disabled={isAdding} onClick={close}>
            {result ? "Close" : "Cancel"}
          </Button>
          <Button
            variant="contained"
            disabled={users.length === 0 || isTooLong}
            loading={isAdding}
            onClick={handleAdd}
          >
            {users.length > 1 ? `Add ${users.length} people` : "Add"}
          </Button>
        </>
      }
    >
      <div className="flex flex-col gap-4">
        {canJoin && !result && (
          <div className="flex flex-col items-start gap-2 rounded-box bg-surface-muted p-3">
            <p>
              Students can join by themselves. Send them the link to this
              course.
            </p>
            <Button
              startIcon={<ContentCopy />}
              onClick={() =>
                navigator.clipboard
                  .writeText(`${window.location.origin}/courses/${courseId}`)
                  .then(
                    () => toast.success("Link copied"),
                    () => toast.error("The link could not be copied"),
                  )
              }
            >
              Copy link
            </Button>
          </div>
        )}
        <div aria-live="polite" className="flex flex-col gap-4 empty:hidden">
          {isAdding && (
            <div>
              <p className="mb-2">
                Looking up {users.length === 1 ? "1 person" : "people"}. A long
                list can take up to half a minute.
              </p>
              <LinearProgress aria-label="Adding members" />
            </div>
          )}
          {error && <Alert severity="error">{error}</Alert>}
          {result && <AddMembersResult result={result} />}
        </div>
        <TextField
          label="User names or e-mail addresses"
          value={text}
          onChange={(event) => setText(event.target.value)}
          disabled={isAdding}
          multiline
          minRows={3}
          maxRows={10}
          fullWidth
          error={isTooLong}
          helperText={
            isTooLong
              ? `These are ${users.length} people. At most ${MAX_ENTRIES} can be added at once.`
              : "You can paste a list, separated by lines, commas, semicolons or spaces."
          }
          slotProps={{
            htmlInput: { autoCapitalize: "none", spellCheck: false },
          }}
        />
        <TextField
          select
          label="Role"
          value={role}
          onChange={(event) => setRole(event.target.value as UserRoleInCourse)}
          disabled={isAdding}
          helperText={
            role === "ADMINISTRATOR"
              ? "Administrators can change everything in the course, including its members."
              : undefined
          }
          fullWidth
        >
          {roles.map((role) => (
            <MenuItem key={role} value={role}>
              {roleNames[role]}
            </MenuItem>
          ))}
        </TextField>
      </div>
    </AppDialog>
  );
}
