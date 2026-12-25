import type { SubmissionDetailsQuery } from "@/__generated__/SubmissionDetailsQuery.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { LoadingState } from "@/components/ui/LoadingState";
import { Suspense } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { ResultPanel } from "./ResultPanel";

export const submissionDetailsQuery = graphql`
  query SubmissionDetailsQuery($id: UUID!) {
    programmingSubmission(id: $id) {
      id
      ...ResultPanelFragment
    }
  }
`;

type Props = {
  submissionId: string;
  /**
   * State of its build. With another one the result is loaded again: the page
   * around it loads only the points of a new result, not the tests.
   */
  buildState: string;
  /** Points of the whole exercise. */
  totalCredits: number;
  isCounted?: boolean;
  /** Staff see all tests and read about "the student" instead of "you". */
  forStaff?: boolean;
  /** Offered for tests that did not pass. */
  onAskTutor?: (test: string) => void;
};

/** Results and log of one submission; loads them itself. */
export function SubmissionDetails(props: Props) {
  return (
    <Suspense fallback={<LoadingState label="Loading results" />}>
      <Details {...props} />
    </Suspense>
  );
}

function Details({ submissionId, buildState, ...props }: Props) {
  const { programmingSubmission } = useLazyLoadQuery<SubmissionDetailsQuery>(
    submissionDetailsQuery,
    { id: submissionId },
    { fetchKey: buildState, fetchPolicy: "store-and-network" },
  );
  return programmingSubmission ? (
    <ResultPanel _submission={programmingSubmission} {...props} />
  ) : (
    <EmptyState title="This hand-in does not exist any more" />
  );
}
