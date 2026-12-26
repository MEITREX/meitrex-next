import type { pageCourseListQuery } from "@/__generated__/pageCourseListQuery.graphql";
import { useSettingsAccess } from "@/components/admin-settings/useSettingsAccess";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { PageView, usePageView } from "@/src/currentView";
import { Add, Search, SearchOff } from "@mui/icons-material";
import { Alert, Button, InputAdornment, TextField } from "@mui/material";
import dayjs from "dayjs";
import { Link, useSearchParams } from "@/src/navigation";
import { useEffect, useState, useTransition } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { CourseListItem } from "./CourseListItem";
import { useJoinCourse } from "./useJoinCourse";

type Course = pageCourseListQuery["response"]["courses"]["elements"][number];

const PAGE_SIZE = 50;
/** The server gives no more at once. */
const MAX_SIZE = 1000;

export default function CourseCatalogue() {
  const [pageView] = usePageView();
  const isLecturerView = pageView === PageView.Lecturer;
  const { isSuperUser, canCreateCourses } = useSettingsAccess();

  const [search, setSearch] = useState("");
  const [request, setRequest] = useState({ term: "", size: PAGE_SIZE });
  const [isLoading, startTransition] = useTransition();
  const term = search.trim();
  useEffect(() => {
    if (term === request.term) return;
    const timer = setTimeout(
      () => startTransition(() => setRequest({ term, size: PAGE_SIZE })),
      300,
    );
    return () => clearTimeout(timer);
  }, [term, request.term]);

  const { courses, currentUserInfo } = useLazyLoadQuery<pageCourseListQuery>(
    graphql`
      query pageCourseListQuery($filter: CourseFilter, $size: Int!) {
        courses(filter: $filter, pagination: { size: $size }) {
          elements {
            id
            startDate
            endDate
            ...CourseListItemFragment
          }
          pagination {
            hasNext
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
              description
              startYear
              published
              ...CourseListItemFragment
            }
          }
        }
      }
    `,
    {
      filter: catalogueFilter(request.term, !isLecturerView),
      size: request.size,
    },
  );

  const roles = new Map(
    currentUserInfo.courseMemberships.map(({ courseId, role }) => [
      courseId,
      role,
    ]),
  );
  const isStaff = ({ id }: { id: string }) =>
    roles.get(id) === "TUTOR" || roles.get(id) === "ADMINISTRATOR";
  /** Complete, unlike the catalogue, which can be long. */
  const isMine = (course: { id: string }) =>
    isLecturerView ? isStaff(course) : roles.has(course.id);

  const myCourses = currentUserInfo.courseMemberships
    .map(({ course }) => course)
    .filter((course) => isLecturerView || course.published)
    .filter((course) => isMine(course) && matches(course, term))
    .toSorted((a, b) => a.title.localeCompare(b.title));
  const otherCourses = courses.elements.filter((course) => !isMine(course));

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

        {courses.pagination.hasNext &&
          (request.size < MAX_SIZE ? (
            <Button
              className="self-start"
              disabled={isLoading}
              onClick={() =>
                startTransition(() =>
                  setRequest({
                    ...request,
                    size: Math.min(request.size * 2, MAX_SIZE),
                  }),
                )
              }
            >
              Show more
            </Button>
          ) : (
            <p className="text-sm text-fg-muted">
              There are more courses. Search for the one you need.
            </p>
          ))}

        {myCourses.length + otherCourses.length === 0 && (
          <EmptyState
            title={request.term ? "No course found" : "No courses yet"}
            icon={request.term ? <SearchOff /> : undefined}
          >
            {request.term
              ? "Try another word, or part of the title."
              : "Published courses appear here."}
          </EmptyState>
        )}
      </div>
    </main>
  );
}

/** The same rule as in [matches], for the server. */
function catalogueFilter(term: string, publishedOnly: boolean) {
  const contains = { contains: term, ignoreCase: true };
  const found = [{ title: contains }, { description: contains }];
  return {
    and: [
      ...(publishedOnly ? [{ published: true }] : []),
      ...(term
        ? [
            {
              or: /^\d{4}$/.test(term)
                ? [...found, { startYear: { equals: Number(term) } }]
                : found,
            },
          ]
        : []),
    ],
  };
}

function matches(
  course: {
    title: string;
    description: string;
    startYear: number | null | undefined;
  },
  term: string,
): boolean {
  const lowerCase = term.toLowerCase();
  return (
    course.title.toLowerCase().includes(lowerCase) ||
    course.description.toLowerCase().includes(lowerCase) ||
    String(course.startYear ?? "") === term
  );
}
