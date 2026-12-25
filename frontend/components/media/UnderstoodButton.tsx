import type { UnderstoodButtonFragment$key } from "@/__generated__/UnderstoodButtonFragment.graphql";
import type { UnderstoodButtonMutation } from "@/__generated__/UnderstoodButtonMutation.graphql";
import { toRequestError, useRequest } from "@/src/request";
import { Check } from "@mui/icons-material";
import { Button } from "@mui/material";
import dayjs from "dayjs";
import { useState } from "react";
import toast from "react-hot-toast";
import { graphql, useFragment } from "react-relay";

/** Counts the file as work on the content, at most once a day. */
export function UnderstoodButton({
  _record,
}: {
  _record: UnderstoodButtonFragment$key;
}) {
  const { id, userProgressData } = useFragment(
    graphql`
      fragment UnderstoodButtonFragment on MediaRecord {
        id
        userProgressData {
          dateWorkedOn
        }
      }
    `,
    _record,
  );
  const [logWork, isRunning] = useRequest<UnderstoodButtonMutation>(graphql`
    mutation UnderstoodButtonMutation($id: UUID!) {
      logMediaRecordWorkedOn(mediaRecordId: $id) {
        ...UnderstoodButtonFragment
      }
    }
  `);
  const [isMarked, setMarked] = useState(false);

  const { dateWorkedOn } = userProgressData;
  const isDone =
    isMarked ||
    (!!dateWorkedOn && Math.abs(dayjs().diff(dateWorkedOn, "hour")) < 24);

  return (
    <Button
      variant="contained"
      disabled={isDone || isRunning}
      startIcon={isDone ? <Check /> : undefined}
      onClick={async () => {
        try {
          await logWork({ id });
          setMarked(true);
        } catch (error) {
          toast.error(toRequestError(error).message);
        }
      }}
    >
      {isDone ? "Understood" : "Mark as understood"}
    </Button>
  );
}
