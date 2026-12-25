import type { ChapterDialogCreateMutation } from "@/__generated__/ChapterDialogCreateMutation.graphql";
import type { ChapterDialogUpdateMutation } from "@/__generated__/ChapterDialogUpdateMutation.graphql";
import { DialogBase } from "@/components/DialogBase";
import {
  type ChapterData,
  dialogSections,
  validationSchema,
} from "@/components/dialogs/chapterDialog";
import dayjs from "dayjs";
import { useMemo, useState } from "react";
import { graphql, useMutation } from "react-relay";

/** Adds a chapter, or changes the given one. */
export function ChapterDialog({
  course,
  chapter,
  number,
  onClose,
}: {
  course: {
    readonly id: string;
    readonly startDate: string;
    readonly endDate: string;
  };
  chapter?: {
    readonly id: string;
    readonly title: string;
    readonly description: string;
    readonly startDate: string;
    readonly suggestedStartDate?: string | null;
    readonly suggestedEndDate?: string | null;
  };
  /** Place of the chapter in the course. */
  number: number;
  onClose: () => void;
}) {
  const [error, setError] = useState<Error | null>(null);
  const [createChapter, isCreating] = useMutation<ChapterDialogCreateMutation>(
    graphql`
      mutation ChapterDialogCreateMutation($chapter: CreateChapterInput!) {
        createChapter(input: $chapter) {
          id
          course {
            id
            chapters {
              elements {
                id
                title
                description
                number
                startDate
                endDate
                suggestedStartDate
                suggestedEndDate
                ...LecturerChapterFragment
              }
            }
          }
        }
      }
    `,
  );
  const [updateChapter, isUpdating] = useMutation<ChapterDialogUpdateMutation>(
    graphql`
      mutation ChapterDialogUpdateMutation($chapter: UpdateChapterInput!) {
        updateChapter(input: $chapter) {
          id
          title
          description
          number
          startDate
          endDate
          suggestedStartDate
          suggestedEndDate
        }
      }
    `,
  );

  const courseStart = useMemo(() => dayjs(course.startDate), [course]);
  const courseEnd = useMemo(() => dayjs(course.endDate), [course]);
  const sections = useMemo(
    () => dialogSections(courseStart, courseEnd),
    [courseStart, courseEnd],
  );
  const schema = useMemo(
    () => validationSchema(courseStart, courseEnd),
    [courseStart, courseEnd],
  );
  const initialValues = useMemo<ChapterData>(
    () => ({
      title: chapter?.title ?? "",
      description: chapter?.description ?? "",
      startDate: toDay(chapter?.startDate),
      suggestedStartDate: toDay(chapter?.suggestedStartDate),
      suggestedEndDate: toDay(chapter?.suggestedEndDate),
    }),
    [chapter],
  );

  function handleSubmit(values: ChapterData) {
    // The fields only show days, but the server also compares the time.
    const between = (value: dayjs.Dayjs, first: dayjs.Dayjs) =>
      value.isBefore(first)
        ? first
        : value.isAfter(courseEnd)
          ? courseEnd
          : value;
    const startDate = between(values.startDate!, courseStart);
    const suggestedStartDate =
      values.suggestedStartDate &&
      between(values.suggestedStartDate, startDate);
    const suggestedEndDate =
      values.suggestedEndDate &&
      between(values.suggestedEndDate, suggestedStartDate ?? startDate);
    const input = {
      title: values.title,
      description: values.description,
      number,
      startDate: startDate.toISOString(),
      endDate: course.endDate,
      suggestedStartDate: suggestedStartDate?.toISOString() ?? null,
      suggestedEndDate: suggestedEndDate?.toISOString() ?? null,
    };
    setError(null);
    const callbacks = { onCompleted: onClose, onError: setError };
    if (chapter) {
      updateChapter({
        variables: { chapter: { id: chapter.id, ...input } },
        ...callbacks,
      });
    } else {
      createChapter({
        variables: { chapter: { courseId: course.id, ...input } },
        ...callbacks,
      });
    }
  }

  return (
    <DialogBase
      open
      title={chapter ? "Edit chapter" : "Add chapter"}
      sections={sections}
      initialValues={initialValues}
      validationSchema={schema}
      onClose={onClose}
      onSubmit={handleSubmit}
      error={error}
      clearError={() => setError(null)}
      inProgress={isCreating || isUpdating}
    />
  );
}

const toDay = (date?: string | null) => (date ? dayjs(date) : null);
