import type { ForumApiForumMembersQuery } from "@/__generated__/ForumApiForumMembersQuery.graphql";
import type { ForumApiNamesQuery } from "@/__generated__/ForumApiNamesQuery.graphql";
import { DELETED_USER_ID } from "@/src/deletedUser";
import { publicName } from "@/src/publicName";
import { type RefObject, useEffect, useRef } from "react";
import { fetchQuery, useRelayEnvironment } from "react-relay";
import { forumApiForumMembersQuery, forumApiNamesQuery } from "../api/ForumApi";
import type { MentionedUser } from "./MentionSuggestion";

/**
 * The members of the course by name. They come in a ref, because an editor
 * that is made anew for them would lose what has been typed so far.
 */
export function useMentionableUsers(
  courseId: string | undefined,
): RefObject<readonly MentionedUser[]> {
  const environment = useRelayEnvironment();
  const users = useRef<readonly MentionedUser[]>([]);

  useEffect(() => {
    if (!courseId) return;
    let isCurrent = true;
    const options = { fetchPolicy: "store-or-network" } as const;

    async function load(id: string) {
      const members = await fetchQuery<ForumApiForumMembersQuery>(
        environment,
        forumApiForumMembersQuery,
        { id },
        options,
      ).toPromise();
      const ids = (members?.forumByCourseId?.userIds ?? []).filter(
        (id) => id !== DELETED_USER_ID,
      );
      if (ids.length === 0) return;
      const roles = new Map(
        members?.forumByCourseId?.staff.map(({ userId, role }) => [
          userId,
          role,
        ]),
      );
      const names = await fetchQuery<ForumApiNamesQuery>(
        environment,
        forumApiNamesQuery,
        { ids },
        options,
      ).toPromise();
      if (!isCurrent) return;
      users.current = (names?.findPublicUserInfos ?? [])
        .flatMap((user) =>
          user
            ? [
                {
                  id: user.id,
                  name: publicName(user),
                  role: roles.get(user.id),
                },
              ]
            : [],
        )
        .toSorted((a, b) => a.name.localeCompare(b.name));
    }
    load(courseId).catch((error: unknown) =>
      // Posts can be written without mentions.
      console.warn("Loading the members failed", error),
    );
    return () => {
      isCurrent = false;
    };
  }, [environment, courseId]);

  return users;
}
