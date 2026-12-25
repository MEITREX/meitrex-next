import type { LecturerSubmissionPageDeleteTaskMutation } from "@/__generated__/LecturerSubmissionPageDeleteTaskMutation.graphql";
import type { LecturerSubmissionPageQuery } from "@/__generated__/LecturerSubmissionPageQuery.graphql";
import { formatDateTime, plural } from "@/components/assignment/shared/format";
import { toRequestError, useRequest } from "@/src/request";
import { useIsCourseAdministrator } from "@/components/assignment/shared/useCourseRole";
import { useDeleteContent } from "@/components/assignment/shared/useDeleteContent";
import { PageError } from "@/components/PageError";
import { SubmissionExerciseModal } from "@/components/SubmissionExerciseModal";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { useConfirmation } from "@/src/useConfirmation";
import { Add, DeleteOutlined, EditOutlined } from "@mui/icons-material";
import { Button, Tab, Tabs } from "@mui/material";
import { useState } from "react";
import toast from "react-hot-toast";
import {
  fetchQuery,
  graphql,
  useLazyLoadQuery,
  useRelayEnvironment,
} from "react-relay";
import { FileList } from "./files/FileList";
import { UploadArea } from "./files/UploadArea";
import { useDeleteFile } from "./files/useDeleteFile";
import { useExerciseFiles } from "./files/useFileTargets";
import { useUploadRules } from "./files/useUploadRules";
import { HandInFilter, useHandInFilter } from "./grading/HandInFilter";
import { HandInList } from "./grading/HandInList";
import { byNumber, maxPoints } from "./model";
import { type Task, TaskCard } from "./TaskCard";
import { TaskDialog } from "./TaskDialog";
import { useIsOver } from "@/components/assignment/shared/useIsOver";

const query = graphql`
  query LecturerSubmissionPageQuery($id: UUID!) {
    contentsByIds(ids: [$id]) {
      id
      metadata {
        name
        chapterId
        suggestedDate
        rewardPoints
        tagNames
      }
      ... on SubmissionAssessment {
        assessmentMetadata {
          skillPoints
          skillTypes
          initialLearningInterval
        }
      }
    }
    submissionExerciseForLecturer(assessmentId: $id) {
      endDate
      files {
        id
        name
        downloadUrl
      }
      solutions {
        id
      }
      tasks {
        itemId
        name
        number
        maxScore
        item {
          id
          associatedBloomLevels
          associatedSkills {
            id
            skillName
            skillCategory
            isCustomSkill
            skillLevels {
              remember {
                value
              }
              understand {
                value
              }
              apply {
                value
              }
              analyze {
                value
              }
              evaluate {
                value
              }
              create {
                value
              }
            }
          }
        }
      }
      ...HandInListFragment
    }
  }
`;

/** Where lecturers prepare an exercise, and tutors grade what was handed in. */
export function LecturerSubmissionPage({
  courseId,
  assessmentId,
}: {
  courseId: string;
  assessmentId: string;
}) {
  const canEdit = useIsCourseAdministrator(courseId);
  const environment = useRelayEnvironment();
  const confirm = useConfirmation();
  const { contentsByIds, submissionExerciseForLecturer: exercise } =
    useLazyLoadQuery<LecturerSubmissionPageQuery>(
      query,
      { id: assessmentId },
      { fetchPolicy: "network-only" },
    );
  const rules = useUploadRules(courseId, "material");
  const target = useExerciseFiles(assessmentId);
  const isOver = useIsOver(exercise.endDate);
  const filter = useHandInFilter();
  const [deleteContent, isDeleting] = useDeleteContent(courseId, assessmentId);
  const [tab, setTab] = useState<"exercise" | "handIns">(
    canEdit ? "exercise" : "handIns",
  );
  const [isEditing, setEditing] = useState(false);
  /** A task, or "new" for the dialog to add one. */
  const [openTask, setOpenTask] = useState<Task | "new">();

  const [removeTask] = useRequest<LecturerSubmissionPageDeleteTaskMutation>(
    graphql`
      mutation LecturerSubmissionPageDeleteTaskMutation(
        $assessmentId: UUID!
        $itemId: UUID!
      ) {
        mutateSubmission(assessmentId: $assessmentId) {
          removeTask(itemId: $itemId) {
            assessmentId
          }
        }
      }
    `,
  );

  async function reload() {
    try {
      await fetchQuery<LecturerSubmissionPageQuery>(environment, query, {
        id: assessmentId,
      }).toPromise();
    } catch (error) {
      toast.error(
        `The page could not be updated. ${toRequestError(error).message}`,
      );
    }
  }
  const deleteFile = useDeleteFile(target, reload);

  async function deleteTask({ itemId, name }: Task) {
    const isSure = await confirm({
      title: "Delete this task?",
      message: `"${name}" and the points given for it will be deleted. This can't be undone.`,
      confirmText: "Delete",
      severity: "error",
    });
    if (!isSure) return;
    try {
      await removeTask({ assessmentId, itemId });
    } catch (error) {
      toast.error(toRequestError(error).message);
    }
    await reload();
  }

  const content = contentsByIds[0];
  if (!content?.assessmentMetadata) {
    return (
      <PageError
        title={content?.metadata.name}
        message="This is not a submission."
      />
    );
  }

  const tasks = byNumber(exercise.tasks);
  const editedTask = openTask === "new" ? undefined : openTask;

  return (
    <main>
      <PageHeader
        title={content.metadata.name}
        subtitle={`${isOver ? "Was due" : "Due"} ${formatDateTime(exercise.endDate)}`}
        back={{ href: `/courses/${courseId}`, label: "Course" }}
        actions={
          canEdit && (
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
                    title: "Delete this submission?",
                    message:
                      "All files that students handed in and their results are deleted, too. This can't be undone.",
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
        aria-label="Submission"
        sx={{ mb: 3 }}
      >
        <Tab value="exercise" label="Submission" />
        <Tab
          value="handIns"
          label={`Hand-ins (${exercise.solutions.length})`}
        />
      </Tabs>

      {tab === "handIns" && (
        <>
          <HandInFilter filter={filter} />
          <HandInList
            courseId={courseId}
            assessmentId={assessmentId}
            exerciseName={content.metadata.name}
            exercise={exercise}
            filter={filter}
          />
        </>
      )}
      {/* only hidden, because files can still be uploading */}
      <div className={tab === "exercise" ? "flex flex-col gap-8" : "hidden"}>
        <section>
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-[19px]/6 font-medium">
              Tasks
              {tasks.length > 0 && (
                <span className="ml-2 text-sm font-normal text-fg-muted">
                  {plural(maxPoints(tasks), "point")} in total
                </span>
              )}
            </h2>
            {canEdit && tasks.length > 0 && (
              <Button
                variant="outlined"
                startIcon={<Add />}
                onClick={() => setOpenTask("new")}
              >
                Add task
              </Button>
            )}
          </div>
          {tasks.length > 0 ? (
            <ul className="flex flex-col gap-3">
              {tasks.map((task) => (
                <TaskCard
                  key={task.itemId}
                  task={task}
                  onEdit={canEdit ? () => setOpenTask(task) : undefined}
                  onDelete={canEdit ? () => deleteTask(task) : undefined}
                />
              ))}
            </ul>
          ) : (
            <EmptyState
              title="No tasks yet"
              action={
                canEdit && (
                  <Button
                    variant="contained"
                    startIcon={<Add />}
                    onClick={() => setOpenTask("new")}
                  >
                    Add task
                  </Button>
                )
              }
            >
              Points are given per task.
            </EmptyState>
          )}
        </section>

        <section>
          <h2 className="mb-3 text-[19px]/6 font-medium">Files for students</h2>
          <div className="flex flex-col gap-3">
            {exercise.files.length > 0 && (
              <FileList
                files={exercise.files}
                onDelete={canEdit ? deleteFile : undefined}
              />
            )}
            {canEdit ? (
              <UploadArea
                target={target}
                rules={rules}
                label="Choose files to add"
                onUploaded={reload}
              />
            ) : (
              exercise.files.length === 0 && (
                <p className="text-fg-muted">There are none.</p>
              )
            )}
          </div>
        </section>
      </div>

      <SubmissionExerciseModal
        isOpen={isEditing}
        onClose={() => setEditing(false)}
        chapterId={content.metadata.chapterId}
        _existingSubmission={{
          id: content.id,
          metadata: content.metadata,
          assessmentMetadata: content.assessmentMetadata,
          endDate: exercise.endDate,
        }}
      />
      {openTask && (
        <TaskDialog
          courseId={courseId}
          assessmentId={assessmentId}
          task={editedTask}
          otherNumbers={tasks
            .filter(({ itemId }) => itemId !== editedTask?.itemId)
            .map(({ number }) => number)}
          onSaved={reload}
          onClose={() => setOpenTask(undefined)}
        />
      )}
    </main>
  );
}
