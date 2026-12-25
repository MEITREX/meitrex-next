import dayjs, { Dayjs } from "dayjs";
import * as yup from "yup";
import { SectionOptions } from "../DialogBase";

export type ChapterData = {
  title: string;
  description: string;
  startDate: Dayjs | null;
  suggestedStartDate: Dayjs | null;
  suggestedEndDate: Dayjs | null;
};

export const dialogSections: (
  courseStart: Dayjs,
  courseEnd: Dayjs,
) => SectionOptions<ChapterData>[] = (courseStart, courseEnd) => {
  const inCourse = {
    minDate: courseStart,
    maxDate: courseEnd,
    defaultMonthDate: courseStart,
  };
  return [
    {
      fields: [
        { key: "title", label: "Title", type: "text", required: true },
        {
          key: "description",
          label: "Description",
          type: "text",
          required: false,
          multiline: true,
        },
      ],
    },
    {
      label: "Opens on",
      subtitle:
        "Before this date, students see the title but can't open the contents",
      fields: [
        {
          key: "startDate",
          label: "Start date",
          type: "date",
          required: true,
          ...inCourse,
        },
      ],
    },
    {
      label: "Planned for",
      subtitle: "Optional. Students see it as the time to work on this chapter",
      fields: [
        {
          key: "suggestedStartDate",
          label: "Suggested start date",
          type: "date",
          required: false,
          beforeOther: "suggestedEndDate",
          afterOther: "startDate",
          ...inCourse,
        },
        {
          key: "suggestedEndDate",
          label: "Suggested end date",
          type: "date",
          required: false,
          afterOther: "suggestedStartDate",
          ...inCourse,
        },
      ],
    },
  ];
};

/** Only days count, since the date fields don't show the time. */
export function validationSchema(
  courseStart: Dayjs,
  courseEnd: Dayjs,
): yup.ObjectSchema<ChapterData> {
  const dayInCourse = yup
    .date()
    .nullable()
    .min(
      courseStart.startOf("day").toDate(),
      "Must not be before the start of the course",
    )
    .max(
      courseEnd.endOf("day").toDate(),
      "Must not be after the end of the course",
    );
  const notBefore = (field: keyof ChapterData, message: string) =>
    dayInCourse.test(
      "not-before",
      message,
      (value, { parent }) =>
        !value ||
        !parent[field] ||
        !dayjs(value).isBefore(parent[field], "day"),
    );

  return yup.object({
    title: yup
      .string()
      .trim()
      .required("Required")
      .max(255, "At most 255 characters"),
    description: yup.string().max(3000, "At most 3,000 characters"),
    startDate: dayInCourse.required("Required"),
    suggestedStartDate: notBefore(
      "startDate",
      "Must not be before the start date",
    ),
    suggestedEndDate: notBefore(
      "suggestedStartDate",
      "Must not be before the suggested start date",
    ),
  }) as unknown as yup.ObjectSchema<ChapterData>;
}
