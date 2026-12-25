import type {
  LecturerUmlPageQuery,
  LecturerUmlPageQuery$data,
} from "@/__generated__/LecturerUmlPageQuery.graphql";
import { toRequestError } from "@/src/request";
import { useIsCourseAdministrator } from "@/components/assignment/shared/useCourseRole";
import { useDeleteContent } from "@/components/assignment/shared/useDeleteContent";
import { PageError } from "@/components/PageError";
import { LoadingState } from "@/components/ui/LoadingState";
import { PageHeader } from "@/components/ui/PageHeader";
import { DeleteOutlined, EditOutlined } from "@mui/icons-material";
import { Button, Tab, Tabs } from "@mui/material";
import { Suspense, useState } from "react";
import toast from "react-hot-toast";
import {
  fetchQuery,
  graphql,
  useLazyLoadQuery,
  useRelayEnvironment,
} from "react-relay";
import { AddUMLAssignmentModal } from "../AddUMLAssignmentModal";
import { ExerciseTab } from "./ExerciseTab";
import { SolutionsTab } from "./SolutionsTab";

const query = graphql`
  query LecturerUmlPageQuery($assessmentId: UUID!) {
    contentsByIds(ids: [$assessmentId]) {
      id
      metadata {
        name
        rewardPoints
        suggestedDate
        tagNames
        chapterId
      }
      ... on Assessment {
        assessmentMetadata {
          skillPoints
          skillTypes
          initialLearningInterval
        }
      }
    }
    getUmlExerciseByAssessmentId(assessmentId: $assessmentId) {
      id
      description
      gradingRules
      totalPoints
      requiredPercentage
      showSolution
      tutorSolution {
        diagramCode
      }
      studentSubmissions {
        id
        studentId
        solutions {
          id
          submittedAt
          evaluationStatus
          diagram {
            diagramCode
          }
          feedback {
            id
            points
            comment
            gradedByTutor
            provisional
            modelDifferences
            withheldComment
            withheldReason
          }
        }
      }
    }
  }
`;

export type UmlExercise =
  LecturerUmlPageQuery$data["getUmlExerciseByAssessmentId"];

/** Where lecturers and tutors look at an exercise and grade diagrams. */
export function LecturerUmlPage({
  courseId,
  assessmentId,
}: {
  courseId: string;
  assessmentId: string;
}) {
  const environment = useRelayEnvironment();
  const isAdministrator = useIsCourseAdministrator(courseId);
  const { contentsByIds, getUmlExerciseByAssessmentId: exercise } =
    useLazyLoadQuery<LecturerUmlPageQuery>(
      query,
      { assessmentId },
      { fetchPolicy: "network-only" },
    );
  const [deleteContent, isDeleting] = useDeleteContent(courseId, assessmentId);
  const [tab, setTab] = useState<"exercise" | "solutions">("exercise");
  const [isEditing, setEditing] = useState(false);

  async function reload() {
    try {
      await fetchQuery<LecturerUmlPageQuery>(environment, query, {
        assessmentId,
      }).toPromise();
    } catch (error) {
      toast.error(
        `The page could not be updated. ${toRequestError(error).message}`,
      );
    }
  }

  const content = contentsByIds[0];
  if (!content?.assessmentMetadata) {
    return (
      <PageError
        title={content?.metadata.name}
        message="This is not a UML exercise."
      />
    );
  }

  return (
    <main>
      <PageHeader
        title={content.metadata.name}
        subtitle="UML exercise"
        back={{ href: `/courses/${courseId}`, label: "Course" }}
        actions={
          isAdministrator && (
            <>
              <Button
                variant="outlined"
                startIcon={<EditOutlined />}
                onClick={() => setEditing(true)}
              >
                Edit
              </Button>
              <Button
                color="error"
                startIcon={<DeleteOutlined />}
                loading={isDeleting}
                onClick={() =>
                  deleteContent({
                    title: "Delete this exercise?",
                    message:
                      "All diagrams and results of students are deleted, too. This can't be undone.",
                  })
                }
              >
                Delete
              </Button>
            </>
          )
        }
      />
      <Tabs
        value={tab}
        onChange={(_, value) => setTab(value)}
        aria-label="Exercise"
        sx={{ mb: 3 }}
      >
        <Tab value="exercise" label="Exercise" />
        <Tab value="solutions" label="Solutions" />
      </Tabs>

      {tab === "exercise" ? (
        <ExerciseTab
          exercise={exercise}
          waitingDays={
            content.assessmentMetadata.initialLearningInterval ?? undefined
          }
        />
      ) : (
        <Suspense fallback={<LoadingState label="Loading students" />}>
          <SolutionsTab
            courseId={courseId}
            assessmentId={assessmentId}
            exercise={exercise}
            onReload={reload}
          />
        </Suspense>
      )}

      {isEditing && (
        <AddUMLAssignmentModal
          open
          onClose={() => setEditing(false)}
          onUpdated={reload}
          assessmentId={assessmentId}
          chapterId={content.metadata.chapterId}
          initialData={{
            description: exercise.description,
            gradingRules: exercise.gradingRules ?? "",
            diagramCode: exercise.tutorSolution?.diagramCode ?? "",
            totalPoints: exercise.totalPoints,
            requiredPercentage: exercise.requiredPercentage ?? 0.5,
            showSolution: exercise.showSolution,
            metadata: content.metadata,
            assessmentMetadata: content.assessmentMetadata,
          }}
        />
      )}
    </main>
  );
}
