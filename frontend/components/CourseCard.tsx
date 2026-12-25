import type {
  CourseCardFragment$key,
  YearDivision,
} from "@/__generated__/CourseCardFragment.graphql";
import type { SuggestionFragment$key } from "@/__generated__/SuggestionFragment.graphql";
import { Card } from "@/components/ui/Card";
import { LinearProgress } from "@mui/material";
import dayjs from "dayjs";
import { Link } from "@/src/navigation";
import { graphql, useFragment } from "react-relay";
import { Suggestion } from "./Suggestion";

export const yearDivisionToString: Record<YearDivision, string> = {
  FIRST_SEMESTER: "Winter semester",
  SECOND_SEMESTER: "Summer semester",
  FIRST_TRIMESTER: "1st trimester",
  SECOND_TRIMESTER: "2nd trimester",
  THIRD_TRIMESTER: "3rd trimester",
  FIRST_QUARTER: "1st quarter",
  SECOND_QUARTER: "2nd quarter",
  THIRD_QUARTER: "3rd quarter",
  FOURTH_QUARTER: "4th quarter",

  "%future added value": "Unknown",
};

export const yearDivisionToStringShort: Record<YearDivision, string> = {
  FIRST_SEMESTER: "Winter",
  SECOND_SEMESTER: "Summer",
  FIRST_TRIMESTER: "1st trim.",
  SECOND_TRIMESTER: "2nd trim.",
  THIRD_TRIMESTER: "3rd trim.",
  FIRST_QUARTER: "Q1",
  SECOND_QUARTER: "Q2",
  THIRD_QUARTER: "Q3",
  FOURTH_QUARTER: "Q4",

  "%future added value": "Unknown",
};

/** "Winter 2026", or only the year if the course has no term. */
export function formatTerm({
  startDate,
  yearDivision,
}: {
  startDate: string;
  yearDivision: YearDivision | null | undefined;
}) {
  const year = dayjs(startDate).year();
  return yearDivision
    ? `${yearDivisionToStringShort[yearDivision]} ${year}`
    : String(year);
}

/** "Starts 12 Oct 2026" or "Ended 3 Feb 2026"; undefined while it runs. */
export function describePeriod(course: { startDate: string; endDate: string }) {
  if (dayjs().isBefore(course.startDate)) {
    return `Starts ${formatDate(course.startDate)}`;
  }
  if (dayjs().isAfter(course.endDate)) {
    return `Ended ${formatDate(course.endDate)}`;
  }
  return undefined;
}

const formatDate = (date: string) => dayjs(date).format("D MMM YYYY");

/** A course on the dashboard of a student. */
export function CourseCard({
  _course,
  suggestions = [],
  progress,
  available = true,
  heading,
}: {
  _course: CourseCardFragment$key;
  /** Shown from 900px; phones have the list of next steps instead. */
  suggestions?: readonly SuggestionFragment$key[];
  /** Percentage of the contents that are done. */
  progress?: number;
  /** False for courses that cannot be opened now. */
  available?: boolean;
  /** The heading above the card, so that the card does not repeat the term. */
  heading?: string;
}) {
  const course = useFragment(
    graphql`
      fragment CourseCardFragment on Course {
        id
        title
        startDate
        endDate
        yearDivision
      }
    `,
    _course,
  );
  const term = formatTerm(course);
  const percentage = Math.round(progress ?? 0);

  return (
    <Card
      as="li"
      className={`relative flex flex-col gap-3 ${
        available ? "max-wide:hover:bg-surface-hover" : ""
      }`}
    >
      <div className="flex items-start justify-between gap-3">
        <h3 className="min-w-0 text-base font-medium wrap-anywhere">
          {available ? (
            <Link
              href={`/courses/${course.id}`}
              // On phones the whole card is the link.
              className="hover:underline max-wide:after:absolute max-wide:after:inset-0"
            >
              {course.title}
            </Link>
          ) : (
            course.title
          )}
        </h3>
        {term !== heading && (
          <span className="flex-none text-[13px]/6 text-fg-muted">{term}</span>
        )}
      </div>

      {available ? (
        <>
          <div className="flex items-center gap-3 text-[13px] text-fg-muted">
            <LinearProgress
              variant="determinate"
              color="success"
              value={percentage}
              aria-label={`Progress in ${course.title}`}
              sx={{ flexGrow: 1 }}
            />
            <span className="flex-none">{percentage}% done</span>
          </div>
          <div className="flex flex-col items-start gap-2 border-t border-line pt-3 max-wide:hidden">
            {suggestions.map((suggestion, index) => (
              <Suggestion
                key={index}
                courseId={course.id}
                _suggestion={suggestion}
              />
            ))}
            {suggestions.length === 0 && (
              <p className="text-sm text-fg-muted">
                You are all set. There is nothing to do right now.
              </p>
            )}
          </div>
        </>
      ) : (
        <p className="text-sm text-fg-muted">
          {describePeriod(course) ?? "Not available right now"}
        </p>
      )}
    </Card>
  );
}
