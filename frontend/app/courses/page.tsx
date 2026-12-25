import type { pageCourseListQuery } from "@/__generated__/pageCourseListQuery.graphql";
import { useSettingsAccess } from "@/components/admin-settings/useSettingsAccess";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { PageView, usePageView } from "@/src/currentView";
import { Add, Search, SearchOff } from "@mui/icons-material";
import { Alert, Button, InputAdornment, TextField } from "@mui/material";
import dayjs from "dayjs";
import { partition } from "lodash-es";
import { Link, useSearchParams } from "@/src/navigation";
import { useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { CourseListItem } from "./CourseListItem";
import { useJoinCourse } from "./useJoinCourse";

type Course = pageCourseListQuery["response"]["courses"]["elements"][number];

export default function CourseCatalogue() {
  const [pageView] = usePageView();
  const isLecturerView = pageView === PageView.Lecturer;
  const { isSuperUser, canCreateCourses } = useSettingsAccess();

  const { courses, currentUserInfo } = useLazyLoadQuery<pageCourseListQuery>(
    graphql`
      query pageCourseListQuery($filter: CourseFilter) {
        courses(filter: $filter) {
          elements {
            id
            title
            description
            startYear
            startDate
            endDate
            ...CourseListItemFragment
          }
        }
        currentUserInfo {
          id
          courseMemberships {
            role
            courseId
            course {
              id
              title
            }
          }
        }
      }
    `,
    { filter: isLecturerView ? undefined : { published: true } },
  );

  const roles = new Map(
    currentUserInfo.courseMemberships.map(({ courseId, role }) => [
      courseId,
      role,
    ]),
  );
  const isStaff = ({ id }: Course) =>
    roles.get(id) === "TUTOR" || roles.get(id) === "ADMINISTRATOR";

  const [search, setSearch] = useState("");
  const [myCourses, otherCourses] = partition(
    courses.elements.filter((course) => matches(course, search)),
    (course) => (isLecturerView ? isStaff(course) : roles.has(course.id)),
  );

  const searchParams = useSearchParams();
  const [hasLeft, setHasLeft] = useState(searchParams.has("leftCourse"));
  const joining = useJoinCourse(currentUserInfo.id);

  function renderAction(course: Course) {
    const isMember = roles.has(course.id);
    if (isLecturerView && isSuperUser) {
      return (
        <Button
          variant="outlined"
          disabled={joining.isPending}
          onClick={() =>
            isMember
              ? joining.makeAdministrator(course.id)
              : joining.joinAsAdministrator(course.id)
          }
        >
          {isMember ? "Become lecturer" : "Join as lecturer"}
        </Button>
      );
    }
    const isRunning =
      dayjs().isAfter(course.startDate) && !dayjs().isAfter(course.endDate);
    if (!isRunning) return null;
    return (
      <Button
        variant="outlined"
        disabled={joining.isPending}
        onClick={() =>
          isMember
            ? joining.openAsStudent(course.id)
            : joining.joinAsStudent(course.id)
        }
      >
        {isMember
          ? "Open as student"
          : isLecturerView
            ? "Join as student"
            : "Join course"}
      </Button>
    );
  }

  return (
    <main>
      <PageHeader
        title="Courses"
        actions={
          isLecturerView &&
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
      <div className="flex max-w-4xl flex-col gap-4">
        {hasLeft && (
          <Alert severity="success" onClose={() => setHasLeft(false)}>
            You have left the course.
          </Alert>
        )}
        {joining.error && (
          <Alert severity="error" onClose={joining.clearError}>
            {joining.error}
          </Alert>
        )}

        <TextField
          fullWidth
          size="small"
          placeholder="Search by title, description or year"
          value={search}
          onChange={(event) => setSearch(event.target.value)}
          slotProps={{
            htmlInput: { type: "search", "aria-label": "Search courses" },
            input: {
              sx: { minHeight: "var(--mx-tap)" },
              startAdornment: (
                <InputAdornment position="start">
                  <Search />
                </InputAdornment>
              ),
            },
          }}
        />

        {myCourses.length > 0 && (
          <section>
            <h2 className="mb-3 text-[19px]/6 font-medium">My courses</h2>
            <ul className="flex flex-col gap-3">
              {myCourses.map((course) => (
                <CourseListItem
                  key={course.id}
                  _course={course}
                  isLink
                  note={
                    !isLecturerView && isStaff(course) ? "Lecturer" : undefined
                  }
                />
              ))}
            </ul>
          </section>
        )}

        {otherCourses.length > 0 && (
          <section>
            <h2 className="mb-3 text-[19px]/6 font-medium">
              {myCourses.length > 0 ? "Other courses" : "All courses"}
            </h2>
            <ul className="flex flex-col gap-3">
              {otherCourses.map((course) => (
                <CourseListItem
                  key={course.id}
                  _course={course}
                  action={renderAction(course)}
                />
              ))}
            </ul>
          </section>
        )}

        {myCourses.length + otherCourses.length === 0 && (
          <EmptyState
            title={search ? "No course found" : "No courses yet"}
            icon={search ? <SearchOff /> : undefined}
          >
            {search
              ? "Try another word, or part of the title."
              : "Published courses appear here."}
          </EmptyState>
        )}
      </div>
    </main>
  );
}

function matches(
  { title, description, startYear }: Course,
  search: string,
): boolean {
  const term = search.trim().toLowerCase();
  return (
    title.toLowerCase().includes(term) ||
    description.toLowerCase().includes(term) ||
    String(startYear ?? "").includes(term)
  );
}
