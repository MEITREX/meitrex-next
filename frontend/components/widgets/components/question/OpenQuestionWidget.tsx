import type { ForumApiOpenQuestionQuery } from "@/__generated__/ForumApiOpenQuestionQuery.graphql";
import { forumApiOpenQuestionQuery } from "@/components/forum/api/ForumApi";
import ThreadList from "@/components/forum/thread/ThreadList";
import WidgetWrapper, {
  WidgetMessage,
  type WidgetProps,
} from "@/components/widgets/common/WidgetWrapper";
import { useLazyLoadQuery } from "react-relay";

export default function OpenQuestionWidget({
  courseId,
  feedback,
}: WidgetProps) {
  const { openQuestionByCourseId: questions } =
    useLazyLoadQuery<ForumApiOpenQuestionQuery>(
      forumApiOpenQuestionQuery,
      { id: courseId },
      { fetchPolicy: "network-only" },
    );

  return (
    <WidgetWrapper
      title="Open questions"
      linkHref={`/courses/${courseId}/forum`}
      linkLabel="Forum"
      feedback={feedback}
    >
      {questions.length > 0 ? (
        <ThreadList threads={questions} />
      ) : (
        <WidgetMessage>All questions have been answered.</WidgetMessage>
      )}
    </WidgetWrapper>
  );
}
