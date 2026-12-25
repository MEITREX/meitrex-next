import { QuizTutorFeedbackQuery } from "@/__generated__/QuizTutorFeedbackQuery.graphql";
import { QuizTutorFeedbackSubscription } from "@/__generated__/QuizTutorFeedbackSubscription.graphql";
import { onReconnect } from "@/src/RelayEnvironment";
import { AutoAwesomeOutlined } from "@mui/icons-material";
import { useEffect, useMemo, useState } from "react";
import {
  fetchQuery,
  graphql,
  useRelayEnvironment,
  useSubscription,
} from "react-relay";
import type { GraphQLSubscriptionConfig } from "relay-runtime";

/** Clocks of browser and server may differ a little. */
const CLOCK_TOLERANCE_MS = 60_000;

/** What the tutor says about the result; it arrives some seconds later. */
export function QuizTutorFeedback({
  quizId,
  userId,
  submittedAt,
}: {
  quizId: string;
  userId: string;
  submittedAt: number;
}) {
  const environment = useRelayEnvironment();
  const [text, setText] = useState<string | null>(null);

  useSubscription(
    useMemo<GraphQLSubscriptionConfig<QuizTutorFeedbackSubscription>>(
      () => ({
        subscription: graphql`
          subscription QuizTutorFeedbackSubscription($userId: UUID!) {
            proactiveFeedbackAdded(userId: $userId) {
              id
              assessmentId
              feedbackText
            }
          }
        `,
        variables: { userId },
        onNext(response) {
          const feedback = response?.proactiveFeedbackAdded;
          if (feedback?.assessmentId === quizId) setText(feedback.feedbackText);
        },
        // The feedback is an extra: without it the result is still complete.
        onError: () => {},
      }),
      [quizId, userId],
    ),
  );

  // Feedback sent while the connection was down does not arrive again.
  useEffect(
    () =>
      onReconnect(() => {
        fetchQuery<QuizTutorFeedbackQuery>(
          environment,
          graphql`
            query QuizTutorFeedbackQuery($quizId: UUID!) {
              proactiveFeedback(assessmentId: $quizId) {
                id
                createdAt
                feedbackText
              }
            }
          `,
          { quizId },
          { fetchPolicy: "network-only" },
        ).subscribe({
          next({ proactiveFeedback: feedback }) {
            const isNew =
              feedback &&
              Date.parse(feedback.createdAt) >=
                submittedAt - CLOCK_TOLERANCE_MS;
            if (isNew) setText(feedback.feedbackText);
          },
          error: () => {},
        });
      }),
    [environment, quizId, submittedAt],
  );

  if (!text) return null;
  return (
    <section role="status" className="rounded-card bg-primary-soft p-5">
      <h3 className="mb-1 flex items-center gap-1.5 font-medium">
        <AutoAwesomeOutlined fontSize="small" />
        Feedback from the tutor
      </h3>
      <p className="wrap-anywhere whitespace-pre-wrap">{text}</p>
    </section>
  );
}
