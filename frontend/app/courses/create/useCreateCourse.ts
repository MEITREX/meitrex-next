import type { useCreateCourseChapterMutation } from "@/__generated__/useCreateCourseChapterMutation.graphql";
import type {
  CreateCourseInput,
  useCreateCourseMutation,
} from "@/__generated__/useCreateCourseMutation.graphql";
import { errorText } from "@/src/request";
import { useRouter } from "@/src/navigation";
import { useState } from "react";
import { graphql, useMutation } from "react-relay";
import type { RecordSourceProxy } from "relay-runtime";

/** Creates a course with empty chapters and opens it. */
export function useCreateCourse() {
  const router = useRouter();
  const [isPending, setPending] = useState(false);
  const [error, setError] = useState<string>();
  /** Set when the course exists but some chapters are missing. */
  const [incompleteCourseId, setIncompleteCourseId] = useState<string>();

  const [createCourse] = useMutation<useCreateCourseMutation>(graphql`
    mutation useCreateCourseMutation($course: CreateCourseInput!) {
      createCourse(input: $course) {
        id
        title
        startDate
        endDate
        startYear
        published
        ...CourseListItemFragment
      }
    }
  `);
  const [createChapter] = useMutation<useCreateCourseChapterMutation>(graphql`
    mutation useCreateCourseChapterMutation($chapter: CreateChapterInput!) {
      createChapter(input: $chapter) {
        id
      }
    }
  `);

  const addCourse = (course: CreateCourseInput) =>
    new Promise<string>((resolve, reject) =>
      createCourse({
        variables: { course },
        updater(store, data) {
          if (data?.createCourse) storeCourse(store, data.createCourse.id);
        },
        onCompleted: ({ createCourse: { id } }) => resolve(id),
        onError: reject,
      }),
    );

  const addChapter = (
    { startDate, endDate }: CreateCourseInput,
    courseId: string,
    number: number,
  ) =>
    new Promise<void>((resolve, reject) =>
      createChapter({
        variables: {
          chapter: {
            courseId,
            number,
            title: `Chapter ${number}`,
            description: "",
            startDate,
            endDate,
          },
        },
        onCompleted: () => resolve(),
        onError: reject,
      }),
    );

  async function create(course: CreateCourseInput, chapterCount: number) {
    setPending(true);
    setError(undefined);

    let courseId: string | undefined;
    try {
      courseId = await addCourse(course);
      for (let number = 1; number <= chapterCount; number++) {
        await addChapter(course, courseId, number);
      }
      router.push(`/courses/${courseId}`);
    } catch (problem) {
      setIncompleteCourseId(courseId);
      setError(errorText(problem));
      setPending(false);
    }
  }

  return {
    create,
    isPending,
    error,
    clearError: () => setError(undefined),
    incompleteCourseId,
  };
}

/** Adds the course to the catalogue and, with its creator, to the navigation. */
function storeCourse(store: RecordSourceProxy, courseId: string) {
  const course = store.get(courseId);
  if (!course) return;

  const catalogue = store.getRoot().getLinkedRecord("courses");
  const listed = catalogue?.getLinkedRecords("elements");
  if (listed) catalogue?.setLinkedRecords([...listed, course], "elements");

  const user = store.getRoot().getLinkedRecord("currentUserInfo");
  const memberships = user?.getLinkedRecords("courseMemberships");
  if (!memberships) return;
  const membership = store.create(
    `client:created-membership:${courseId}`,
    "CourseMembership",
  );
  membership.setValue(courseId, "courseId");
  membership.setValue("ADMINISTRATOR", "role");
  membership.setLinkedRecord(course, "course");
  user?.setLinkedRecords([...memberships, membership], "courseMemberships");
}
