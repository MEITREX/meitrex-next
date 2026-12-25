import type { ProgrammingPageQuery } from "@/__generated__/ProgrammingPageQuery.graphql";
import { PageError } from "@/components/PageError";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { PageView, usePageView } from "@/src/currentView";
import { useCallback } from "react";
import {
  fetchQuery,
  graphql,
  useLazyLoadQuery,
  useRelayEnvironment,
} from "react-relay";
import { formatDate, plural } from "./format";
import { ExerciseActions } from "./staff/ExerciseActions";
import { StaffExercise } from "./staff/StaffExercise";
import { StudentExercise } from "./student/StudentExercise";
import { useIsCourseAdmin } from "./useIsCourseAdmin";
import { usePublicSettings } from "@/src/publicSettings";

const query = graphql`
  query ProgrammingPageQuery($id: UUID!) {
    currentUserInfo {
      id
    }
    programmingLanguageTemplates {
      id
      name
    }
    contentsByIds(ids: [$id]) {
      __typename
      id
      metadata {
        name
        chapterId
      }
      ... on AssignmentAssessment {
        assignment {
          programmingExercise {
            languageTemplate
            dueDate
            totalCredits
            myParticipation {
              id
              dueDate
            }
            # null for students
            setup {
              buildImage
            }
          }
        }
        ...StudentExerciseFragment @alias(as: "student")
        ...StaffExerciseFragment @alias(as: "staff")
      }
    }
  }
`;

/** The page of a programming exercise, for students or for staff. */
export function ProgrammingPage({
  courseId,
  assessmentId,
}: {
  courseId: string;
  assessmentId: string;
}) {
  const environment = useRelayEnvironment();
  const [pageView] = usePageView();
  const { isOn } = usePublicSettings(courseId);
  const isAdmin = useIsCourseAdmin(courseId);
  const data = useLazyLoadQuery<ProgrammingPageQuery>(
    query,
    { id: assessmentId },
    { fetchPolicy: "store-and-network" },
  );

  // The page shows the new data by itself, because it reads from the store.
  const reload = useCallback(async () => {
    await fetchQuery<ProgrammingPageQuery>(
      environment,
      query,
      { id: assessmentId },
      { networkCacheConfig: { force: true } },
    )
      .toPromise()
      .catch(() => {}); // what is shown stays
  }, [environment, assessmentId]);

  const content = data.contentsByIds[0];
  if (content?.__typename !== "AssignmentAssessment") {
    return <PageError message="There is no programming exercise here." />;
  }
  const { name, chapterId } = content.metadata;
  const back = { href: `/courses/${courseId}`, label: "Course" };
  const exercise = content.assignment?.programmingExercise;
  if (!exercise || !content.student || !content.staff) {
    return (
      <main>
        <PageHeader title={name} back={back} />
        <EmptyState title="Programming exercises are switched off" />
      </main>
    );
  }

  const isStaff = exercise.setup != null;
  const showsStaffView = isStaff && pageView === PageView.Lecturer;

  const language =
    data.programmingLanguageTemplates.find(
      ({ id }) => id === exercise.languageTemplate,
    )?.name ?? exercise.languageTemplate;
  const dueDate = showsStaffView
    ? exercise.dueDate
    : (exercise.myParticipation?.dueDate ?? exercise.dueDate);

  return (
    <main>
      <PageHeader
        title={name}
        subtitle={[
          language,
          dueDate && `due ${formatDate(dueDate)}`,
          plural(exercise.totalCredits, "point"),
        ]
          .filter(Boolean)
          .join(" · ")}
        back={back}
        actions={
          showsStaffView && isAdmin ? (
            <ExerciseActions
              courseId={courseId}
              chapterId={chapterId}
              assessmentId={assessmentId}
            />
          ) : undefined
        }
      />
      {showsStaffView ? (
        <StaffExercise
          _content={content.staff}
          courseId={courseId}
          isAdmin={isAdmin}
          onChange={reload}
        />
      ) : (
        <StudentExercise
          _content={content.student}
          isStaff={isStaff}
          name={name}
          hasTutor={isOn("ai.tutor.available")}
          showsFeedback={isOn("ai.proactive-feedback.available")}
          userId={data.currentUserInfo.id}
          onChange={reload}
        />
      )}
    </main>
  );
}
