import type { ForumApiNamesQuery } from "@/__generated__/ForumApiNamesQuery.graphql";
import type {
  ForumApiStaffQuery,
  UserRoleInCourse,
} from "@/__generated__/ForumApiStaffQuery.graphql";
import { useDecorations } from "@/components/items/useDecorations";
import type { Decorations } from "@/components/items/logic/GetItems";
import { DELETED_USER_ID } from "@/src/deletedUser";
import { publicName } from "@/src/publicName";
import {
  createContext,
  type ReactNode,
  useEffect,
  useMemo,
  useState,
} from "react";
import { fetchQuery, useRelayEnvironment } from "react-relay";
import { forumApiNamesQuery, forumApiStaffQuery } from "../api/ForumApi";
import { useForumPlace } from "../useForum";

export type AuthorRef = {
  readonly id: string;
  /** Then the id is made up for this thread, except for the author. */
  readonly anonymous: boolean;
};

type Authors = {
  /** Null for users who no longer exist, undefined while loading. */
  names: ReadonlyMap<string, string | null>;
  decorations: ReadonlyMap<string, Decorations>;
  /** Of those who teach the course; empty outside of one. */
  roles: ReadonlyMap<string, UserRoleInCourse>;
  /** Tells several anonymous authors of a thread apart, from 1. */
  numbers: ReadonlyMap<string, number>;
};

export const AuthorsContext = createContext<Authors>({
  names: new Map(),
  decorations: new Map(),
  roles: new Map(),
  numbers: new Map(),
});

/** Loads names and pictures of all authors below with one request each. */
export function AuthorsProvider({
  authors,
  isThread = false,
  children,
}: {
  authors: readonly AuthorRef[];
  /** Only in one thread the same id means the same anonymous person. */
  isThread?: boolean;
  children: ReactNode;
}) {
  // The server must not be asked for a made-up id, and the own id of an
  // anonymous post needs no name.
  const knownIds = [
    ...new Set(
      authors
        .filter((a) => !a.anonymous && a.id !== DELETED_USER_ID)
        .map(({ id }) => id),
    ),
  ];
  const names = useNames(knownIds);
  const decorations = useDecorations(knownIds);
  const roles = useStaffRoles(useForumPlace().courseId);

  const anonymousIds = isThread
    ? [
        ...new Set(
          authors
            .filter((a) => a.anonymous && a.id !== DELETED_USER_ID)
            .map(({ id }) => id),
        ),
      ].join()
    : "";
  const value = useMemo(() => {
    const ids = anonymousIds.split(",").filter(Boolean);
    return {
      names,
      decorations,
      roles,
      numbers: new Map(
        ids.length > 1 ? ids.map((id, index) => [id, index + 1]) : [],
      ),
    };
  }, [names, decorations, roles, anonymousIds]);

  return (
    <AuthorsContext.Provider value={value}>{children}</AuthorsContext.Provider>
  );
}

function useStaffRoles(courseId: string) {
  const environment = useRelayEnvironment();
  const [roles, setRoles] = useState<ReadonlyMap<string, UserRoleInCourse>>(
    () => new Map(),
  );

  useEffect(() => {
    if (!courseId) return;
    const subscription = fetchQuery<ForumApiStaffQuery>(
      environment,
      forumApiStaffQuery,
      { courseId },
      { fetchPolicy: "store-or-network" },
    ).subscribe({
      next: ({ forumByCourseId }) =>
        setRoles(
          new Map(
            forumByCourseId?.staff.map(({ userId, role }) => [userId, role]),
          ),
        ),
      error: (error: Error) => console.warn("Loading roles failed", error),
    });
    return () => subscription.unsubscribe();
  }, [environment, courseId]);

  return roles;
}

function useNames(ids: readonly string[]) {
  const environment = useRelayEnvironment();
  const [names, setNames] = useState<ReadonlyMap<string, string | null>>(
    () => new Map(),
  );
  const missing = ids.filter((id) => !names.has(id)).join();

  useEffect(() => {
    if (!missing) return;
    const asked = missing.split(",");
    const subscription = fetchQuery<ForumApiNamesQuery>(
      environment,
      forumApiNamesQuery,
      { ids: asked },
      { fetchPolicy: "store-or-network" },
    ).subscribe({
      next: ({ findPublicUserInfos }) => {
        const found = new Map(
          findPublicUserInfos.flatMap((user) =>
            user ? [[user.id, publicName(user)] as const] : [],
          ),
        );
        setNames(
          (old) =>
            new Map([
              ...old,
              ...asked.map((id) => [id, found.get(id) ?? null] as const),
            ]),
        );
      },
      // The posts can be read without the names.
      error: (error: Error) => console.warn("Loading names failed", error),
    });
    return () => subscription.unsubscribe();
  }, [environment, missing]);

  return names;
}
