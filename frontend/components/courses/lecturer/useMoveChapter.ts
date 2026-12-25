import type { useMoveChapterMutation } from "@/__generated__/useMoveChapterMutation.graphql";
import { useRequest } from "@/src/request";
import { useState } from "react";
import { graphql } from "react-relay";
import { toastError } from "./toastError";

type Chapter = useMoveChapterMutation["variables"]["chapter"];

/** Moves a chapter to another place by numbering the chapters again. */
export function useMoveChapter(chapters: readonly Chapter[]) {
  const [isMoving, setIsMoving] = useState(false);
  const [update] = useRequest<useMoveChapterMutation>(graphql`
    mutation useMoveChapterMutation($chapter: UpdateChapterInput!) {
      updateChapter(input: $chapter) {
        id
        number
      }
    }
  `);

  async function move(from: number, to: number) {
    const ordered = [...chapters];
    ordered.splice(to, 0, ...ordered.splice(from, 1));
    setIsMoving(true);
    try {
      await Promise.all(
        ordered.map(
          (
            {
              id,
              title,
              description,
              number,
              startDate,
              endDate,
              suggestedStartDate,
              suggestedEndDate,
            },
            index,
          ) =>
            number !== index + 1 &&
            update({
              chapter: {
                id,
                title,
                description,
                number: index + 1,
                startDate,
                endDate,
                suggestedStartDate,
                suggestedEndDate,
              },
            }),
        ),
      );
    } catch (error) {
      toastError(error);
    } finally {
      setIsMoving(false);
    }
  }

  return [move, isMoving] as const;
}
