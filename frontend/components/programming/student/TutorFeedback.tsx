import type { TutorFeedbackQuery } from "@/__generated__/TutorFeedbackQuery.graphql";
import type { TutorFeedbackSubscription } from "@/__generated__/TutorFeedbackSubscription.graphql";
import { Card } from "@/components/ui/Card";
import { TutorMarkdown } from "@/components/tutor/TutorMarkdown";
import { AutoAwesomeOutlined } from "@mui/icons-material";
import { Suspense, useMemo, useState, useTransition } from "react";
import { graphql, useLazyLoadQuery, useSubscription } from "react-relay";
import type { GraphQLSubscriptionConfig } from "relay-runtime";
import { formatDate } from "../format";

type Props = { assessmentId: string; userId: string };

/** What the AI tutor wrote about the result, if it wrote something. */
export function TutorFeedback(props: Props) {
  return (
    <Suspense fallback={null}>
      <Feedback {...props} />
    </Suspense>
  );
}

function Feedback({ assessmentId, userId }: Props) {
  const [fetchKey, setFetchKey] = useState(0);
  const [, startTransition] = useTransition();
  const { proactiveFeedback: feedback } = useLazyLoadQuery<TutorFeedbackQuery>(
    graphql`
      query TutorFeedbackQuery($assessmentId: UUID!) {
        proactiveFeedback(assessmentId: $assessmentId) {
          id
          feedbackText
          createdAt
        }
      }
    `,
    { assessmentId },
    { fetchKey, fetchPolicy: "store-and-network" },
  );

  // It is written some seconds after the build.
  useSubscription(
    useMemo<GraphQLSubscriptionConfig<TutorFeedbackSubscription>>(
      () => ({
        subscription: graphql`
          subscription TutorFeedbackSubscription($userId: UUID!) {
            proactiveFeedbackAdded(userId: $userId) {
              id
              assessmentId
            }
          }
        `,
        variables: { userId },
        onNext: (data) => {
          if (data?.proactiveFeedbackAdded.assessmentId === assessmentId) {
            startTransition(() => setFetchKey((key) => key + 1));
          }
        },
        onError: () => {}, // the text is there after the next visit
      }),
      [assessmentId, userId],
    ),
  );

  if (!feedback) return null;
  return (
    <Card muted as="section" aria-labelledby="feedback">
      <h2
        id="feedback"
        className="mb-2 flex items-center gap-2 text-base font-medium"
      >
        <AutoAwesomeOutlined fontSize="small" className="text-primary" />
        Feedback of the AI tutor
      </h2>
      <TutorMarkdown text={feedback.feedbackText} />
      <p className="mt-2 text-[13px]/[18px] text-fg-muted">
        Written by an AI on {formatDate(feedback.createdAt)}. It can be wrong.
      </p>
    </Card>
  );
}
