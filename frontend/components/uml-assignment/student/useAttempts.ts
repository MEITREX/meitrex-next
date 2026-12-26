import type { useAttemptsCreateMutation } from "@/__generated__/useAttemptsCreateMutation.graphql";
import type { useAttemptsEvaluateMutation } from "@/__generated__/useAttemptsEvaluateMutation.graphql";
import type { useAttemptsQuery } from "@/__generated__/useAttemptsQuery.graphql";
import type { useAttemptsSaveMutation } from "@/__generated__/useAttemptsSaveMutation.graphql";
import { useReopened, useSearchParams } from "@/src/navigation";
import { toRequestError, useRequest } from "@/src/request";
import { useCallback, useEffect, useState } from "react";
import {
  fetchQuery,
  graphql,
  useLazyLoadQuery,
  useRelayEnvironment,
} from "react-relay";
import type { RecordSourceSelectorProxy } from "relay-runtime";
import { codeOrExample, stateOf } from "../model";

const POLL_MS = 5_000;

const query = graphql`
  query useAttemptsQuery($assessmentId: UUID!, $studentId: UUID!) {
    currentUserInfo {
      id
      realmRoles
      courseMemberships {
        role
        course {
          id
        }
      }
    }
    contentsByIds(ids: [$assessmentId]) {
      id
      metadata {
        name
      }
      isAvailableToBeWorkedOn
      ... on Assessment {
        assessmentMetadata {
          initialLearningInterval
        }
      }
    }
    getUmlExerciseByAssessmentId(assessmentId: $assessmentId) {
      id
      courseId
      description
      totalPoints
      requiredPercentage
      tutorSolution {
        diagramCode
      }
      solutionsByStudent(studentId: $studentId) {
        id
        diagram {
          diagramCode
        }
        submittedAt
        evaluationStatus
        feedback {
          id
          comment
          points
          gradedByTutor
          provisional
        }
      }
    }
  }
`;

/** Loads the attempts of a student, and saves, submits and starts them. */
export function useAttempts(assessmentId: string, studentId: string) {
  const environment = useRelayEnvironment();
  const {
    contentsByIds,
    currentUserInfo,
    getUmlExerciseByAssessmentId: exercise,
  } = useLazyLoadQuery<useAttemptsQuery>(
    query,
    { assessmentId, studentId },
    { fetchPolicy: "network-only" },
  );
  const attempts = exercise.solutionsByStudent;

  /** Undefined for the newest, which is the draft if there is one. */
  const linkedId = useSearchParams().get("attempt") ?? undefined;
  const [selectedId, setSelectedId] = useState(linkedId);
  /** Code of the draft that is not saved yet. */
  const [edited, setEdited] = useState<string>();

  const [runSave, isSaving] = useRequest<useAttemptsSaveMutation>(graphql`
    mutation useAttemptsSaveMutation(
      $assessmentId: UUID!
      $diagram: UmlDiagramInput!
      $studentId: UUID!
      $solutionId: UUID
      $submit: Boolean!
    ) {
      mutateUmlExercise(assessmentId: $assessmentId) {
        saveStudentSolution(
          diagram: $diagram
          studentId: $studentId
          submit: $submit
          solutionId: $solutionId
        ) {
          id
          diagram {
            diagramCode
          }
          submittedAt
          evaluationStatus
          feedback {
            id
            comment
            points
            gradedByTutor
            provisional
          }
        }
      }
    }
  `);
  const [runCreate, isCreating] = useRequest<useAttemptsCreateMutation>(graphql`
    mutation useAttemptsCreateMutation(
      $assessmentId: UUID!
      $studentId: UUID!
      $createFromPrevious: Boolean!
    ) {
      mutateUmlExercise(assessmentId: $assessmentId) {
        createUmlSolution(
          studentId: $studentId
          createFromPrevious: $createFromPrevious
        ) {
          id
          diagram {
            diagramCode
          }
          submittedAt
          evaluationStatus
          feedback {
            id
            comment
            points
            gradedByTutor
            provisional
          }
        }
      }
    }
  `);
  const [runEvaluate, isRequesting] = useRequest<useAttemptsEvaluateMutation>(
    graphql`
      mutation useAttemptsEvaluateMutation(
        $assessmentId: UUID!
        $studentId: UUID!
      ) {
        mutateUmlExercise(assessmentId: $assessmentId) {
          evaluateLatestSolution(studentId: $studentId) {
            id
            evaluationStatus
          }
        }
      }
    `,
  );

  const reload = useCallback(async () => {
    await fetchQuery<useAttemptsQuery>(environment, query, {
      assessmentId,
      studentId,
    }).toPromise();
  }, [environment, assessmentId, studentId]);

  useReopened(() => {
    setSelectedId(linkedId);
    reload().catch(() => {});
  });

  const isEvaluating = attempts.some(
    (attempt) => stateOf(attempt) === "evaluating",
  );
  useEffect(() => {
    if (!isEvaluating) return;
    const timer = setInterval(() => {
      // a missed answer is no problem, the next one follows soon
      if (!document.hidden) reload().catch(() => {});
    }, POLL_MS);
    return () => clearInterval(timer);
  }, [isEvaluating, reload]);

  const draft = attempts.find(({ submittedAt }) => !submittedAt);
  const newest = attempts.at(-1);
  const selected = attempts.find(({ id }) => id === selectedId) ?? newest;
  // before the first attempt there is only something to draw
  const isEditable = !selected?.submittedAt;
  const savedCode = codeOrExample(draft?.diagram.diagramCode);
  const code = isEditable
    ? (edited ?? savedCode)
    : selected.diagram.diagramCode;
  const hasUnsaved = edited !== undefined && edited !== savedCode;

  function addAttempt(store: RecordSourceSelectorProxy, id?: string) {
    const record = store.get(exercise.id);
    const added = id && store.get(id);
    const known = record?.getLinkedRecords("solutionsByStudent", { studentId });
    if (
      !record ||
      !added ||
      !known ||
      known.some((old) => old?.getDataID() === id)
    ) {
      return;
    }
    record.setLinkedRecords([...known, added], "solutionsByStudent", {
      studentId,
    });
  }

  async function store(submit: boolean, semanticModel?: string) {
    const diagramCode = edited ?? savedCode;
    const { mutateUmlExercise } = await runSave(
      {
        assessmentId,
        studentId,
        diagram: { diagramCode, semanticModel },
        // without one the server starts the first attempt
        solutionId: draft?.id ?? null,
        submit,
      },
      (records, data) =>
        addAttempt(records, data?.mutateUmlExercise.saveStudentSolution?.id),
    );
    // keep what was typed in the meantime
    setEdited((old) => (old === diagramCode ? undefined : old));
    return mutateUmlExercise.saveStudentSolution;
  }

  async function submit() {
    const { getSemanticModel } =
      await import("@/components/hylimo/semanticModelGenerator");
    let semanticModel: string;
    try {
      semanticModel = JSON.stringify(
        await getSemanticModel(edited ?? savedCode),
      );
    } catch (error) {
      throw new InvalidDiagramError((error as Error).message);
    }
    return store(true, semanticModel);
  }

  async function start(createFromPrevious: boolean) {
    await runCreate(
      { assessmentId, studentId, createFromPrevious },
      (s, data) => addAttempt(s, data?.mutateUmlExercise.createUmlSolution.id),
    );
    setEdited(undefined);
    setSelectedId(undefined);
  }

  const content = contentsByIds[0];
  return {
    exercise,
    content,
    /** Days between two attempts; undefined if there can be only one. */
    waitingDays:
      content?.assessmentMetadata?.initialLearningInterval ?? undefined,
    /** Tutors may try an exercise whenever they like. */
    isTutor:
      currentUserInfo.realmRoles.includes("SUPER_USER") ||
      currentUserInfo.courseMemberships.some(
        ({ role, course }) =>
          course.id === exercise.courseId && role !== "STUDENT",
      ),
    attempts,
    selected,
    select: setSelectedId,
    code,
    edit: setEdited,
    isEditable,
    hasUnsaved,
    save: () => store(false),
    submit,
    start,
    evaluateAgain: () => runEvaluate({ assessmentId, studentId }),
    isBusy: isSaving || isCreating || isRequesting,
  };
}

/** The code of the diagram has mistakes, so it can't be handed in. */
export class InvalidDiagramError extends Error {}

export const messageOf = (error: unknown) =>
  error instanceof InvalidDiagramError
    ? error.message
    : toRequestError(error).message;
