import { yearDivisionToString } from "@/components/CourseCard";
import type { YearDivision } from "@/__generated__/StudentCourseLayoutCourseIdQuery.graphql";
import dayjs from "dayjs";

/** "Winter semester 2026", or only the year for courses outside of terms. */
export function courseTerm(course: {
  readonly startDate: string;
  readonly startYear?: number | null;
  readonly yearDivision?: YearDivision | null;
}) {
  const year = course.startYear ?? dayjs(course.startDate).year();
  return course.yearDivision
    ? `${yearDivisionToString[course.yearDivision]} ${year}`
    : `${year}`;
}
