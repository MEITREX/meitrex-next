import type { ExtensionFormMutation } from "@/__generated__/ExtensionFormMutation.graphql";
import { Alert, Button } from "@mui/material";
import { DateTimePicker } from "@mui/x-date-pickers";
import dayjs, { type Dayjs } from "dayjs";
import { useState } from "react";
import { graphql, useMutation } from "react-relay";
import { errorText } from "@/src/request";
import { formatDate } from "../format";

/** Gives one student more time. */
export function ExtensionForm({
  participationId,
  dueDate,
  exerciseDueDate,
  isAdmin,
  isReleased,
}: {
  participationId: string;
  /** The date that holds for the student now. */
  dueDate: string | null | undefined;
  exerciseDueDate: string | null | undefined;
  isAdmin: boolean;
  /** Then the server refuses every change. */
  isReleased: boolean;
}) {
  const [value, setValue] = useState<Dayjs | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [save, isSaving] = useMutation<ExtensionFormMutation>(graphql`
    mutation ExtensionFormMutation(
      $participationId: UUID!
      $dueDate: DateTime
    ) {
      setProgrammingExtension(
        participationId: $participationId
        dueDate: $dueDate
      ) {
        id
        dueDate
        canPush
        pushBlockedReason
      }
    }
  `);

  if (!exerciseDueDate || !dueDate) {
    return <p>The exercise has no due date.</p>;
  }
  const isExtended = Date.parse(dueDate) !== Date.parse(exerciseDueDate);

  function submit(date: string | null) {
    setError(null);
    save({
      variables: { participationId, dueDate: date },
      onCompleted: () => setValue(null),
      onError: setError,
    });
  }

  return (
    <div className="flex flex-col gap-3">
      <p>
        {formatDate(dueDate)}
        {isExtended && ` (extended from ${formatDate(exerciseDueDate)})`}
      </p>
      {isAdmin && isReleased && (
        <p className="text-sm text-fg-muted">
          Students have seen the results of the hidden tests, so the date
          can&apos;t be changed any more.
        </p>
      )}
      {isAdmin && !isReleased && (
        <div className="flex flex-wrap items-center gap-2">
          <DateTimePicker
            label="New due date"
            ampm={false}
            value={value}
            minDateTime={dayjs(exerciseDueDate)}
            onChange={setValue}
          />
          <Button
            variant="outlined"
            loading={isSaving}
            disabled={
              !value?.isValid() || !value.isAfter(dayjs(exerciseDueDate))
            }
            onClick={() => value && submit(value.toISOString())}
          >
            Extend
          </Button>
          {isExtended && (
            <Button
              color="inherit"
              disabled={isSaving}
              onClick={() => submit(null)}
            >
              Remove extension
            </Button>
          )}
        </div>
      )}
      {error != null && <Alert severity="error">{errorText(error)}</Alert>}
    </div>
  );
}
