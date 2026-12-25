import type { CourseListItemFragment$key } from "@/__generated__/CourseListItemFragment.graphql";
import { describePeriod, formatTerm } from "@/components/CourseCard";
import { Card } from "@/components/ui/Card";
import { Link } from "@/src/navigation";
import type { ReactNode } from "react";
import { graphql, useFragment } from "react-relay";

/** One course of the catalogue: a link for members, else with an action. */
export function CourseListItem({
  _course,
  isLink = false,
  note,
  action,
}: {
  _course: CourseListItemFragment$key;
  isLink?: boolean;
  /** For example the role of the user in the course. */
  note?: string;
  action?: ReactNode;
}) {
  const course = useFragment(
    graphql`
      fragment CourseListItemFragment on Course {
        id
        title
        description
        startDate
        endDate
        yearDivision
        published
      }
    `,
    _course,
  );

  const details = [
    formatTerm(course),
    describePeriod(course),
    course.published ? undefined : "Not published",
    note,
  ].filter(Boolean);

  const content = (
    <div className="min-w-0 flex-1 basis-64">
      <h3 className="text-base font-medium wrap-anywhere">{course.title}</h3>
      <p className="text-[13px] text-fg-muted">{details.join(" · ")}</p>
      {course.description && (
        <p className="mt-1 line-clamp-3 max-w-prose text-sm text-fg-muted wrap-anywhere">
          {course.description}
        </p>
      )}
    </div>
  );

  return (
    <li>
      {isLink ? (
        <Card as={Link} href={`/courses/${course.id}`}>
          {content}
        </Card>
      ) : (
        <Card className="flex flex-wrap items-center gap-x-6 gap-y-3">
          {content}
          {action}
        </Card>
      )}
    </li>
  );
}
