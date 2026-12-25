import type { ForumApiCurrentUserQuery } from "@/__generated__/ForumApiCurrentUserQuery.graphql";
import { useParams } from "@/src/navigation";
import { useLazyLoadQuery } from "react-relay";
import { forumApiCurrentUserQuery } from "./api/ForumApi";

/** The forum of the page: that of a course, or of one of its contents. */
export function useForumPlace() {
  const { courseId = "", mediaId } = useParams<{
    courseId?: string;
    mediaId?: string;
  }>();
  return {
    courseId,
    /** Set if only threads about one content are shown. */
    contentId: mediaId,
    href: mediaId
      ? `/courses/${courseId}/media/${mediaId}/forum`
      : `/courses/${courseId}/forum`,
  };
}

/** The user, and whether they may delete posts of others and choose answers. */
export function useForumUser(courseId?: string) {
  const { currentUserInfo } = useLazyLoadQuery<ForumApiCurrentUserQuery>(
    forumApiCurrentUserQuery,
    {},
  );
  return {
    id: currentUserInfo.id,
    isModerator:
      currentUserInfo.realmRoles.includes("SUPER_USER") ||
      currentUserInfo.courseMemberships.some(
        (membership) =>
          membership.courseId === courseId &&
          (membership.role === "TUTOR" || membership.role === "ADMINISTRATOR"),
      ),
  };
}
