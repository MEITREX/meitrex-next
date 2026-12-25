import type { studentStudentQuery } from "@/__generated__/studentStudentQuery.graphql";
import type { SuggestionFragment$key } from "@/__generated__/SuggestionFragment.graphql";
import { CourseCard, formatTerm } from "@/components/CourseCard";
import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { Suggestion } from "@/components/Suggestion";
import { Card } from "@/components/ui/Card";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { Button, MenuItem, TextField } from "@mui/material";
import { groupBy, orderBy, zip } from "lodash-es";
import { Link } from "@/src/navigation";
import { useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { PlayerTypeSurveyPrompt } from "./PlayerTypeSurveyPrompt";

const MAX_NEXT_STEPS = 3;

type Sorting = "yearDivision" | "title" | "startYear";
type Membership =
  studentStudentQuery["response"]["currentUserInfo"]["availableCourseMemberships"][number];

export default function StudentPage() {
  const { playerTypes } = useFeatures();
  const { currentUserInfo } = useLazyLoadQuery<studentStudentQuery>(
    graphql`
      query studentStudentQuery {
        currentUserInfo {
          id
          availableCourseMemberships {
            role
            course {
              id
              title
              startDate
              startYear
              yearDivision
              userProgress {
                progress
              }
              suggestions(amount: 3) {
                ...SuggestionFragment
              }
              ...CourseCardFragment
            }
          }
          unavailableCourseMemberships {
            role
            course {
              id
              startDate
              ...CourseCardFragment
            }
          }
        }
      }
    `,
    {},
    // Shows what is known at once, then what has been learned since.
    { fetchPolicy: "store-and-network" },
  );

  const [sorting, setSorting] = useState<Sorting>("yearDivision");
  const available = currentUserInfo.availableCourseMemberships.map(
    ({ course }) => course,
  );
  const unavailable = orderBy(
    currentUserInfo.unavailableCourseMemberships.map(({ course }) => course),
    "startDate",
    "desc",
  );

  return (
    <main>
      {playerTypes && <PlayerTypeSurveyPrompt userId={currentUserInfo.id} />}
      <PageHeader title="Dashboard" />

      {available.length + unavailable.length === 0 && (
        <EmptyState
          title="No courses yet"
          action={
            <Button component={Link} href="/courses" variant="contained">
              Find a course
            </Button>
          }
        >
          Courses you join appear here, with what to do next.
        </EmptyState>
      )}

      {available.length > 0 && (
        <>
          <NextSteps courses={available} />
          <div className="mb-3 flex min-h-tap items-center justify-between gap-3">
            <h2 className="text-[19px]/6 font-medium">My courses</h2>
            {available.length > 1 && (
              <TextField
                select
                size="small"
                label="Sort by"
                value={sorting}
                onChange={(event) => setSorting(event.target.value as Sorting)}
                sx={{ minWidth: 140 }}
              >
                <MenuItem value="yearDivision">Semester</MenuItem>
                <MenuItem value="title">Title</MenuItem>
                <MenuItem value="startYear">Year</MenuItem>
              </TextField>
            )}
          </div>
          {group(available, sorting).map(([title, courses]) => (
            <section key={title} className="mb-6">
              {title && <h3 className="mb-2 text-fg-muted">{title}</h3>}
              <CourseGrid>
                {courses.map((course) => (
                  <CourseCard
                    key={course.id}
                    _course={course}
                    heading={title}
                    suggestions={course.suggestions}
                    progress={course.userProgress.progress}
                  />
                ))}
              </CourseGrid>
            </section>
          ))}
        </>
      )}

      {unavailable.length > 0 && (
        <details open={available.length === 0}>
          <summary className="min-h-tap w-fit cursor-pointer rounded-control py-2.5 pr-2 font-medium">
            Upcoming and past courses ({unavailable.length})
          </summary>
          <CourseGrid>
            {unavailable.map((course) => (
              <CourseCard key={course.id} _course={course} available={false} />
            ))}
          </CourseGrid>
        </details>
      )}
    </main>
  );
}

function CourseGrid({ children }: { children: React.ReactNode }) {
  return (
    <ul className="grid grid-cols-[repeat(auto-fill,minmax(min(100%,300px),1fr))] gap-3 wide:gap-4">
      {children}
    </ul>
  );
}

/** What to do first, across all courses. Wide screens show it per course. */
function NextSteps({ courses }: { courses: Membership["course"][] }) {
  // The best suggestion of every course comes before the second best of any.
  const steps = zip(
    ...courses.map((course) =>
      course.suggestions.map((suggestion) => ({ course, suggestion })),
    ),
  )
    .flat()
    .filter((step) => step !== undefined)
    .slice(0, MAX_NEXT_STEPS);

  return (
    <Card muted className="mb-5 wide:hidden">
      <h2 className="mb-2 font-medium">Next steps</h2>
      {steps.length === 0 && (
        <p className="text-sm text-fg-muted">
          You are all set. There is nothing to do right now.
        </p>
      )}
      <ul className="flex flex-col gap-3">
        {steps.map(({ course, suggestion }, index) => (
          <li key={index} className="flex flex-col gap-1">
            <span className="text-[13px] text-fg-muted wrap-anywhere">
              {course.title}
            </span>
            <Suggestion
              courseId={course.id}
              _suggestion={suggestion as SuggestionFragment$key}
            />
          </li>
        ))}
      </ul>
    </Card>
  );
}

/** Courses under their headings, newest first; one list when sorted by title. */
function group(
  courses: Membership["course"][],
  sorting: Sorting,
): [title: string, courses: Membership["course"][]][] {
  if (sorting === "title") {
    return [["", orderBy(courses, ({ title }) => title.toLowerCase())]];
  }
  const newestFirst = orderBy(courses, "startDate", "desc");
  const groups = groupBy(newestFirst, (course) =>
    sorting === "startYear"
      ? // The space keeps the order: objects sort keys that look like numbers.
        `${course.startYear ?? ""} `
      : `${formatTerm(course)} `,
  );
  return Object.entries(groups).map(([title, members]) => [
    title.trim(),
    members,
  ]);
}
