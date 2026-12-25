import type { ForumApiForumActivityUserQuery } from "@/__generated__/ForumApiForumActivityUserQuery.graphql";
import { forumApiForumActivityUserQuery } from "@/components/forum/api/ForumApi";
import { ForumActivityList } from "@/components/profile/ForumActivityList";
import { useLazyLoadQuery } from "react-relay";

export default function ForumPage() {
  const { forumActivityByUserId } =
    useLazyLoadQuery<ForumApiForumActivityUserQuery>(
      forumApiForumActivityUserQuery,
      {},
      { fetchPolicy: "store-and-network" },
    );

  return (
    <ForumActivityList
      entries={forumActivityByUserId}
      hint="Your questions and answers appear here."
    />
  );
}
