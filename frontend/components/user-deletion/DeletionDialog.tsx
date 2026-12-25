import { AppDialog } from "@/components/ui/AppDialog";
import { Alert, Button, TextField } from "@mui/material";
import { type ReactNode, useId, useState } from "react";

/** Asks to type a word before the data of a user is deleted for good. */
export function DeletionDialog({
  title,
  intro,
  isSelf = false,
  confirmation,
  confirmationLabel,
  confirmText,
  error,
  isDeleting,
  onConfirm,
  onClose,
}: {
  title: string;
  intro?: ReactNode;
  /** Whether users delete their own data. */
  isSelf?: boolean;
  /** What has to be typed; upper and lower case make no difference. */
  confirmation: string;
  confirmationLabel: string;
  confirmText: string;
  error?: ReactNode;
  isDeleting: boolean;
  onConfirm: () => void;
  onClose: () => void;
}) {
  const formId = useId();
  const [typed, setTyped] = useState("");
  const isConfirmed =
    typed.trim().toLowerCase() === confirmation.trim().toLowerCase();
  const their = isSelf ? "Your" : "Their";

  return (
    <AppDialog
      open
      title={title}
      // The answer has to be seen.
      onClose={() => !isDeleting && onClose()}
      actions={
        <>
          <Button
            variant="outlined"
            color="inherit"
            disabled={isDeleting}
            onClick={onClose}
          >
            Cancel
          </Button>
          <Button
            type="submit"
            form={formId}
            variant="contained"
            color="error"
            loading={isDeleting}
            disabled={!isConfirmed}
          >
            {confirmText}
          </Button>
        </>
      }
    >
      <form
        id={formId}
        className="flex flex-col gap-4"
        onSubmit={(event) => {
          event.preventDefault();
          if (isConfirmed && !isDeleting) onConfirm();
        }}
      >
        {intro}
        <Consequences title="This is deleted">
          <li>Progress, answers, submissions and grades in all courses</li>
          <li>Repositories of programming exercises</li>
          <li>Points, items, achievements and the player type</li>
          <li>Chats with the tutor, notifications and settings</li>
        </Consequences>
        <Consequences title="This stays, without a name">
          <li>{their} posts in forums</li>
          <li>{their} files that are used in courses</li>
        </Consequences>
        <p className="font-medium">This can&apos;t be undone.</p>
        {error && <Alert severity="error">{error}</Alert>}
        <TextField
          label={confirmationLabel}
          value={typed}
          onChange={(event) => setTyped(event.target.value)}
          disabled={isDeleting}
          autoComplete="off"
          fullWidth
          slotProps={{
            htmlInput: { autoCapitalize: "none", spellCheck: false },
          }}
        />
      </form>
    </AppDialog>
  );
}

function Consequences({
  title,
  children,
}: {
  title: string;
  children: ReactNode;
}) {
  return (
    <section>
      <h3 className="font-medium">{title}</h3>
      <ul className="list-disc pl-6">{children}</ul>
    </section>
  );
}
