import type { pageAssignmentQuery } from "@/__generated__/pageAssignmentQuery.graphql";
import { GradingPage } from "@/components/assignment/GradingPage";
import { StudentAssignmentPage } from "@/components/assignment/StudentAssignmentPage";
import { PageError } from "@/components/PageError";
import { ProgrammingPage } from "@/components/programming/ProgrammingPage";
import { PageView, usePageView } from "@/src/currentView";
import { isUUID } from "@/src/utils";
import { useParams } from "@/src/navigation";
import { graphql, useLazyLoadQuery } from "react-relay";

export default function AssignmentPage() {
  const { assignmentId, courseId } = useParams<{
    assignmentId: string;
    courseId: string;
  }>();

  if (!isUUID(courseId)) {
    return <PageError message="Invalid course id." />;
  }
  if (!isUUID(assignmentId)) {
    return <PageError message="The address of this exercise is not valid." />;
  }
  return <Assignment courseId={courseId} assessmentId={assignmentId} />;
}

/** Programming exercises are graded by tests, everything else by tutors. */
function Assignment(props: { courseId: string; assessmentId: string }) {
  const [pageView] = usePageView();
  const { contentsByIds } = useLazyLoadQuery<pageAssignmentQuery>(
    graphql`
      query pageAssignmentQuery($id: UUID!) {
        contentsByIds(ids: [$id]) {
          id
          __typename
          ... on AssignmentAssessment {
            assignment {
              assignmentType
            }
          }
        }
      }
    `,
    { id: props.assessmentId },
  );

  const content = contentsByIds[0];
  if (content?.__typename !== "AssignmentAssessment") {
    return <PageError message="This exercise does not exist." />;
  }
  if (content.assignment?.assignmentType === "CODE_ASSIGNMENT") {
    return <ProgrammingPage {...props} />;
  }
  return pageView === PageView.Lecturer ? (
    <GradingPage {...props} />
  ) : (
    <StudentAssignmentPage {...props} />
  );
}
