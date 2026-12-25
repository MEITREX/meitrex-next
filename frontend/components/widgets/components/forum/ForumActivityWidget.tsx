import type { ForumApiForumActivityQuery } from "@/__generated__/ForumApiForumActivityQuery.graphql";
import { forumApiForumActivityQuery } from "@/components/forum/api/ForumApi";
import ForumActivity from "@/components/forum/shared/ForumActivity";
import WidgetWrapper, {
  WidgetMessage,
  type WidgetProps,
} from "@/components/widgets/common/WidgetWrapper";
import { useLazyLoadQuery } from "react-relay";

export default function ForumActivityWidget({
  courseId,
  feedback,
}: WidgetProps) {
  const { forumActivity } = useLazyLoadQuery<ForumApiForumActivityQuery>(
    forumApiForumActivityQuery,
    { id: courseId },
    { fetchPolicy: "network-only" },
  );

  return (
    <WidgetWrapper
      title="Forum activity"
      linkHref={`/courses/${courseId}/forum`}
      linkLabel="Forum"
      feedback={feedback}
    >
      {forumActivity.length > 0 ? (
        <div className="flex flex-col gap-2">
          {forumActivity.map((activity, index) => (
            <ForumActivity
              key={activity?.post?.id ?? activity?.thread?.id ?? index}
              data={activity}
            />
          ))}
        </div>
      ) : (
        <WidgetMessage>Nobody has written anything yet.</WidgetMessage>
      )}
    </WidgetWrapper>
  );
}
