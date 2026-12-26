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

/** Changes with the build and with the points, as at the release of hidden tests. */
export const versionOf = ({
  build,
  result,
}: {
  readonly build: { readonly state: string };
  readonly result?: {
    readonly credits: number;
    readonly maxCredits: number;
    readonly unreleasedTests: number;
  } | null;
}) =>
  [
    build.state,
    result?.credits,
    result?.maxCredits,
    result?.unreleasedTests,
  ].join(" ");

type Props = {
  submissionId: string;
  /**
   * From `versionOf`. With another one the result is loaded again: the page
   * around it loads only the points of a new result, not the tests.
   */
  version: string;
  /** Points of the whole exercise. */
  totalCredits: number;
  isCounted?: boolean;
  /** Staff see all tests and read about "the student" instead of "you". */
  forStaff?: boolean;
  /** Template or solution, not the work of a student. */
  isStaffCode?: boolean;
  /** The results of hidden tests were shown to everybody. */
  isReleased?: boolean;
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

function Details({ submissionId, version, ...props }: Props) {
  const { programmingSubmission } = useLazyLoadQuery<SubmissionDetailsQuery>(
    submissionDetailsQuery,
    { id: submissionId },
    { fetchKey: version, fetchPolicy: "store-and-network" },
  );
  return programmingSubmission ? (
    <ResultPanel _submission={programmingSubmission} {...props} />
  ) : (
    <EmptyState title="This hand-in does not exist any more" />
  );
}
