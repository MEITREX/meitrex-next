import type { CourseEventsFeedbackSubscription } from "@/__generated__/CourseEventsFeedbackSubscription.graphql";
import type { CourseEventsLoginMutation } from "@/__generated__/CourseEventsLoginMutation.graphql";
import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { usePublicSettings } from "@/src/publicSettings";
import { useAITutorStore } from "@/stores/aiTutorStore";
import { WIDE } from "@/src/useIsWide";
import { usePathname } from "@/src/navigation";
import { useEffect, useMemo, useRef } from "react";
import { graphql, useMutation, useSubscription } from "react-relay";
import type { GraphQLSubscriptionConfig } from "relay-runtime";

/** What happens in the background while a student has a course open. */
export function CourseEvents({
  courseId,
  userId,
}: {
  courseId: string;
  userId: string;
}) {
  const { isOn } = usePublicSettings(courseId);
  const { loginStreaks } = useFeatures(courseId);
  return (
    <>
      {isOn("ai.proactive-feedback.available") && (
        <ProactiveFeedback userId={userId} />
      )}
      {loginStreaks && <LoginStreak courseId={courseId} />}
    </>
  );
}

/**
 * Shows the tutor's comment on a finished assessment: opens the chat, or on a
 * phone marks the tutor in the navigation. Not in a quiz, and not on the page
 * of the assessment itself: those show it already.
 */
function ProactiveFeedback({ userId }: { userId: string }) {
  const showProactiveFeedback = useAITutorStore(
    (state) => state.showProactiveFeedback,
  );
  // A ref, so that moving to another page does not subscribe again.
  const pathname = usePathname();
  const pathnameRef = useRef(pathname);
  useEffect(() => {
    pathnameRef.current = pathname;
  }, [pathname]);
  useSubscription(
    useMemo<GraphQLSubscriptionConfig<CourseEventsFeedbackSubscription>>(
      () => ({
        subscription: graphql`
          subscription CourseEventsFeedbackSubscription($userId: UUID!) {
            proactiveFeedbackAdded(userId: $userId) {
              id
              assessmentId
              feedbackText
            }
          }
        `,
        variables: { userId },
        onNext: (response) => {
          const feedback = response?.proactiveFeedbackAdded;
          if (!feedback) return;
          const [, , , page, id] = pathnameRef.current.split("/");
          if (page === "quiz" || id === feedback.assessmentId) return;
          showProactiveFeedback(
            feedback.feedbackText,
            window.matchMedia(WIDE).matches,
          );
        },
      }),
      [userId, showProactiveFeedback],
    ),
  );
  return null;
}

/** Opening a course on consecutive days counts towards achievements. */
function LoginStreak({ courseId }: { courseId: string }) {
  const [logIn] = useMutation<CourseEventsLoginMutation>(graphql`
    mutation CourseEventsLoginMutation($courseId: UUID!) {
      loginUser(courseId: $courseId)
    }
  `);
  useEffect(() => {
    logIn({ variables: { courseId }, onError: console.error });
  }, [logIn, courseId]);
  return null;
}
