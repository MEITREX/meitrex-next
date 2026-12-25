import type { GradingPageQuery } from "@/__generated__/GradingPageQuery.graphql";
import { PageError } from "@/components/PageError";
import { EmptyState } from "@/components/ui/EmptyState";
import { LoadingState } from "@/components/ui/LoadingState";
import { PageHeader } from "@/components/ui/PageHeader";
import { useIsWide } from "@/src/useIsWide";
import { DeleteOutlined, EditOutlined } from "@mui/icons-material";
import {
  Alert,
  Button,
  FormControlLabel,
  Switch,
  Tab,
  Tabs,
  TextField,
} from "@mui/material";
import { useEffect, useMemo, useState } from "react";
import toast from "react-hot-toast";
import {
  fetchQuery,
  graphql,
  useLazyLoadQuery,
  useRelayEnvironment,
} from "react-relay";
import {
  AssignmentDescription,
  assignmentSubtitle,
  typeName,
  typeWord,
} from "./AssignmentInfo";
import { EditAssignmentDialog } from "./EditAssignmentDialog";
import { ExercisesTab } from "./exercises/ExercisesTab";
import { GradingPhoneView } from "./grading/GradingPhoneView";
import { GradingTable } from "./grading/GradingTable";
import type { GradedAssignment } from "./grading/model";
import { SaveBar } from "./grading/SaveBar";
import { useGradingTable } from "./grading/useGradingTable";
import { useStudents } from "./grading/useStudents";
import { toRequestError } from "@/src/request";
import { useDeleteContent } from "./shared/useDeleteContent";
import { useIsCourseAdministrator } from "./shared/useCourseRole";
import { useUnsavedGuard } from "./shared/useUnsavedGuard";

const query = graphql`
  query GradingPageQuery($id: UUID!) {
    contentsByIds(ids: [$id]) {
      id
      metadata {
        name
        suggestedDate
        rewardPoints
        chapterId
        tagNames
      }
      ... on AssignmentAssessment {
        assessmentMetadata {
          skillPoints
          skillTypes
          initialLearningInterval
        }
        items {
          id
          associatedBloomLevels
          associatedSkills {
            id
            skillName
            skillCategory
            isCustomSkill
          }
        }
        assignment {
          assignmentType
          date
          description
          totalCredits
          requiredPercentage
          exercises {
            itemId
            number
            totalExerciseCredits
            subexercises {
              itemId
              number
              totalSubexerciseCredits
            }
          }
        }
      }
    }
    getGradingsForAssignment(assessmentId: $id) {
      studentId
      achievedCredits
      exerciseGradings {
        itemId
        achievedCredits
        subexerciseGradings {
          itemId
          achievedCredits
        }
      }
    }
  }
`;

const NO_ASSIGNMENT: GradedAssignment = {};

/** Where tutors enter the credits of an exercise sheet or a test on paper. */
export function GradingPage({
  courseId,
  assessmentId,
}: {
  courseId: string;
  assessmentId: string;
}) {
  const environment = useRelayEnvironment();
  const isWide = useIsWide();
  const isAdministrator = useIsCourseAdministrator(courseId);
  const { contentsByIds, getGradingsForAssignment: gradings } =
    useLazyLoadQuery<GradingPageQuery>(
      query,
      { id: assessmentId },
      { fetchPolicy: "network-only" },
    );
  const content = contentsByIds[0];
  const assignment = content?.assignment;

  const table = useGradingTable(
    assessmentId,
    assignment ?? NO_ASSIGNMENT,
    gradings,
  );
  const [studentState, reloadStudents] = useStudents(
    courseId,
    gradings.map(({ studentId }) => studentId),
  );
  const [deleteContent, isDeleting] = useDeleteContent(courseId, assessmentId);
  const [tab, setTab] = useState<"grades" | "exercises">("grades");
  const [isEditing, setEditing] = useState(false);
  const [openId, setOpenId] = useState<string>();
  const [search, setSearch] = useState("");
  // Fixed when the filter is switched on: a row must not vanish while it is
  // being filled in.
  const [incompleteIds, setIncompleteIds] = useState<Set<string>>();

  const hasUnsaved = table.changes.length + table.invalid.length > 0;
  useUnsavedGuard(
    hasUnsaved,
    "Some points are not saved. They stay on this page until you close or reload the browser tab.",
  );

  const { saveAll } = table;
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key === "s") {
        event.preventDefault();
        void saveAll();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [saveAll]);

  const students = useMemo(
    () => (studentState.status === "ready" ? studentState.students : []),
    [studentState],
  );
  const visible = useMemo(() => {
    const words = search
      .toLowerCase()
      .split(/[\s,]+/)
      .filter(Boolean);
    return students.filter(({ id, name, userName }) => {
      const text = `${name} ${userName}`.toLowerCase();
      return (
        words.every((word) => text.includes(word)) &&
        (!incompleteIds || incompleteIds.has(id))
      );
    });
  }, [students, search, incompleteIds]);

  if (!assignment) {
    return (
      <PageError
        title={content?.metadata.name}
        message="This content is incomplete. Delete it and create it again."
      />
    );
  }

  const totalCredits = assignment.totalCredits ?? 0;
  const isComplete = (studentId: string) => {
    const { status } = table.summaryOf(studentId);
    return status === "passed" || status === "failed";
  };
  const completeCount = students.filter(({ id }) => isComplete(id)).length;

  /** Loads what is stored, and keeps what was typed. */
  async function reload() {
    try {
      const data = await fetchQuery<GradingPageQuery>(environment, query, {
        id: assessmentId,
      }).toPromise();
      if (data) table.replaceSaved(data.getGradingsForAssignment);
    } catch (error) {
      toast.error(
        `The page could not be updated. ${toRequestError(error).message}`,
      );
    }
  }

  return (
    <main>
      <PageHeader
        title={content.metadata.name}
        subtitle={assignmentSubtitle(assignment)}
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
                    title: `Delete this ${typeWord(assignment.assignmentType)}?`,
                    message:
                      "All points of the students are deleted, too. This can't be undone.",
                  })
                }
              >
                Delete
              </Button>
            </>
          )
        }
      />
      <AssignmentDescription text={assignment.description} />

      <Tabs
        value={tab}
        onChange={(_, value) => setTab(value)}
        aria-label={typeName(assignment.assignmentType)}
        sx={{ mb: 2 }}
      >
        <Tab value="grades" label="Grades" />
        <Tab value="exercises" label="Exercises" />
      </Tabs>

      {tab === "exercises" ? (
        <ExercisesTab
          courseId={courseId}
          assessmentId={assessmentId}
          exercises={assignment.exercises ?? []}
          items={content.items ?? []}
          totalCredits={totalCredits}
          hasGradings={Object.values(table.saved).some(
            (row) => Object.keys(row).length > 0,
          )}
          canEdit={isAdministrator}
          onChanged={reload}
        />
      ) : studentState.status === "loading" ? (
        <LoadingState label="Loading students" />
      ) : (
        <>
          {studentState.problem && (
            <Alert
              severity="warning"
              sx={{ mb: 2 }}
              action={
                <Button color="inherit" onClick={reloadStudents}>
                  Try again
                </Button>
              }
            >
              The list of students could not be loaded, so only students who
              already have points are shown. The server says:{" "}
              {studentState.problem}
            </Alert>
          )}
          {students.length === 0 ? (
            <EmptyState title="No students to grade">
              Students appear here once they have joined the course.
            </EmptyState>
          ) : (
            <>
              {(isWide || !openId) && (
                <div className="mb-4 flex flex-wrap items-center gap-x-4 gap-y-2">
                  <TextField
                    label="Search students"
                    type="search"
                    size="small"
                    value={search}
                    onChange={(event) => setSearch(event.target.value)}
                    sx={{ width: { xs: "100%", sm: 280 } }}
                  />
                  <FormControlLabel
                    label="Only incomplete"
                    control={
                      <Switch
                        checked={incompleteIds !== undefined}
                        onChange={(_, isOn) =>
                          setIncompleteIds(
                            isOn
                              ? new Set(
                                  students
                                    .map(({ id }) => id)
                                    .filter((id) => !isComplete(id)),
                                )
                              : undefined,
                          )
                        }
                      />
                    }
                  />
                  <span className="text-fg-muted sm:ml-auto">
                    {completeCount} of {students.length} graded
                  </span>
                </div>
              )}
              {visible.length === 0 ? (
                <EmptyState title="No student matches">
                  Change the search or switch the filter off.
                </EmptyState>
              ) : isWide ? (
                <>
                  <GradingTable
                    table={table}
                    students={visible}
                    totalCredits={totalCredits}
                  />
                  <p className="mt-2 text-[13px] text-fg-muted">
                    An empty cell is not graded; 0 is a grade. Enter and the
                    arrow keys move between cells, Esc brings back what is
                    saved, Ctrl+S saves. You can paste cells from a spreadsheet:
                    they are filled in from the selected cell, in the order of
                    the rows shown here.
                  </p>
                </>
              ) : (
                <>
                  {openId && (
                    <p className="mb-2 text-[13px] text-fg-muted">
                      Leave a field empty if it is not graded; 0 is a grade.
                    </p>
                  )}
                  <GradingPhoneView
                    table={table}
                    students={visible}
                    totalCredits={totalCredits}
                    openId={openId}
                    onOpen={setOpenId}
                  />
                </>
              )}
            </>
          )}
        </>
      )}
      <SaveBar
        table={table}
        students={students}
        openStudentId={isWide ? undefined : openId}
        onReload={reload}
      />

      {isEditing && content.assessmentMetadata && (
        <EditAssignmentDialog
          assessmentId={assessmentId}
          chapterId={content.metadata.chapterId}
          initialMetadata={content.metadata}
          initialAssessmentMetadata={content.assessmentMetadata}
          assignment={assignment}
          onChanged={reload}
          onClose={() => setEditing(false)}
        />
      )}
    </main>
  );
}
