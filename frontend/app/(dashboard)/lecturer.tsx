import type { lecturerLecturerDashboardQuery } from "@/__generated__/lecturerLecturerDashboardQuery.graphql";
import { useSettingsAccess } from "@/components/admin-settings/useSettingsAccess";
import { describePeriod, formatTerm } from "@/components/CourseCard";
import { Card } from "@/components/ui/Card";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { Add } from "@mui/icons-material";
import { Button } from "@mui/material";
import dayjs from "dayjs";
import { orderBy, partition } from "lodash-es";
import { Link } from "@/src/navigation";
import { graphql, useLazyLoadQuery } from "react-relay";

type Course =
  lecturerLecturerDashboardQuery["response"]["currentUserInfo"]["courseMemberships"][number]["course"];

export default function LecturerPage() {
  const { currentUserInfo } = useLazyLoadQuery<lecturerLecturerDashboardQuery>(
    graphql`
      query lecturerLecturerDashboardQuery {
        currentUserInfo {
          id
          courseMemberships {
            role
            courseId
            course {
              id
              title
              startDate
              endDate
              yearDivision
              published
            }
          }
        }
      }
    `,
    {},
  );
  const { canCreateCourses } = useSettingsAccess();

  const courses = orderBy(
    currentUserInfo.courseMemberships
      .filter(({ role }) => role === "ADMINISTRATOR" || role === "TUTOR")
      .map(({ course }) => course),
    "startDate",
    "desc",
  );
  const [past, current] = partition(courses, ({ endDate }) =>
    dayjs().isAfter(endDate),
  );

  return (
    <main>
      <PageHeader
        title="Dashboard"
        actions={
          canCreateCourses && (
            <Button
              component={Link}
              href="/courses/create"
              variant="contained"
              startIcon={<Add />}
            >
              Add course
            </Button>
          )
        }
      />
      {courses.length === 0 && (
        <EmptyState title="No courses yet">
          Courses in which you are a lecturer or tutor appear here.
        </EmptyState>
      )}
      {current.length > 0 && (
        <section className="mb-6">
          <h2 className="mb-3 text-[19px]/6 font-medium">My courses</h2>
          <CourseGrid courses={current} />
        </section>
      )}
      {past.length > 0 && (
        <section>
          <h2 className="mb-3 text-[19px]/6 font-medium">Past courses</h2>
          <CourseGrid courses={past} />
        </section>
      )}
    </main>
  );
}

function CourseGrid({ courses }: { courses: Course[] }) {
  return (
    <ul className="grid grid-cols-[repeat(auto-fill,minmax(min(100%,300px),1fr))] gap-3 wide:gap-4">
      {courses.map((course) => (
        <li key={course.id}>
          <Card as={Link} href={`/courses/${course.id}`} className="h-full">
            <h3 className="text-base font-medium wrap-anywhere">
              {course.title}
            </h3>
            <p className="text-sm text-fg-muted">
              {[
                formatTerm(course),
                describePeriod(course),
                course.published ? undefined : "Not published",
              ]
                .filter(Boolean)
                .join(" · ")}
            </p>
          </Card>
        </li>
      ))}
    </ul>
  );
}
