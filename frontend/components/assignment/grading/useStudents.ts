import { useStudentsMembersQuery } from "@/__generated__/useStudentsMembersQuery.graphql";
import { useStudentsNamesQuery } from "@/__generated__/useStudentsNamesQuery.graphql";
import { useCallback, useEffect, useState } from "react";
import { fetchQuery, graphql, useRelayEnvironment } from "react-relay";
import type { Environment } from "relay-runtime";
import { personName } from "../shared/format";
import { toRequestError } from "@/src/request";

export type Student = { id: string; name: string; userName: string };

type State =
  | { status: "loading" }
  /** `problem`: why only students with credits are listed. */
  | { status: "ready"; students: Student[]; problem?: string };

/** The server answers for at most this many users at once. */
const NAMES_PER_CALL = 1000;

async function loadMembers(environment: Environment, courseId: string) {
  const data = await fetchQuery<useStudentsMembersQuery>(
    environment,
    graphql`
      query useStudentsMembersQuery($courseId: UUID!) {
        coursesByIds(ids: [$courseId]) {
          id
          memberships {
            userId
            role
          }
        }
      }
    `,
    { courseId },
    { fetchPolicy: "network-only" },
  ).toPromise();
  return (data?.coursesByIds[0]?.memberships ?? [])
    .filter(({ role }) => role === "STUDENT")
    .map(({ userId }) => userId);
}

async function loadNames(environment: Environment, ids: string[]) {
  const students: Student[] = [];
  for (let start = 0; start < ids.length; start += NAMES_PER_CALL) {
    const part = ids.slice(start, start + NAMES_PER_CALL);
    const data = await fetchQuery<useStudentsNamesQuery>(
      environment,
      graphql`
        query useStudentsNamesQuery($ids: [UUID!]!) {
          findUserInfos(ids: $ids) {
            id
            firstName
            lastName
            userName
          }
        }
      `,
      { ids: part },
    ).toPromise();
    part.forEach((id, index) => {
      const user = data?.findUserInfos[index];
      students.push({
        id,
        name: personName(user ?? {}),
        userName: user?.userName ?? "",
      });
    });
  }
  return students.sort(
    (a, b) =>
      a.name.localeCompare(b.name) || a.userName.localeCompare(b.userName),
  );
}

/**
 * The students of a course, sorted by name. Falls back to those in `gradedIds`
 * if the members can't be loaded.
 */
export function useStudents(courseId: string, gradedIds: readonly string[]) {
  const environment = useRelayEnvironment();
  const [state, setState] = useState<State>({ status: "loading" });
  // only used as a fallback, so a saved grade must not load the list again
  const [fallbackIds] = useState(gradedIds);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let isCurrent = true;

    async function load(): Promise<State> {
      let ids: string[];
      let problem: string | undefined;
      try {
        ids = await loadMembers(environment, courseId);
      } catch (error) {
        ids = [...fallbackIds];
        problem = toRequestError(error).message;
      }
      try {
        return {
          status: "ready",
          students: await loadNames(environment, ids),
          problem,
        };
      } catch (error) {
        return {
          status: "ready",
          students: [],
          problem: problem ?? toRequestError(error).message,
        };
      }
    }

    void load().then((next) => {
      if (isCurrent) setState(next);
    });
    return () => {
      isCurrent = false;
    };
  }, [environment, courseId, fallbackIds, attempt]);

  const reload = useCallback(() => setAttempt((count) => count + 1), []);
  return [state, reload] as const;
}
