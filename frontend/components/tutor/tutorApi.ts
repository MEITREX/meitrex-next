import type { tutorApiChatQuery } from "@/__generated__/tutorApiChatQuery.graphql";
import type { tutorApiTurnSubscription } from "@/__generated__/tutorApiTurnSubscription.graphql";
import { graphql } from "react-relay";

/*
 * The conversation does not go through Relay's store: useTutorChat puts it
 * together from numbered events, and sends these operations with `execute`.
 */

export type Turn = NonNullable<
  tutorApiChatQuery["response"]["tutorChat"]
>["turns"][number];
export type Step = Turn["steps"][number];
export type Citation = Turn["citations"][number];
export type Source = NonNullable<Citation["source"]>;
export type TurnEvent = tutorApiTurnSubscription["response"]["tutorTurn"];

void graphql`
  fragment tutorApiCitation on TutorCitation {
    ordinal
    number
    claim
    verdict
    source {
      mediaRecordId
      contentId
      courseId
      mediaRecordName
      title
      quote
      pageNumber
      startSeconds
      documentChanged
    }
  }
`;

void graphql`
  fragment tutorApiStep on TutorStep {
    id
    tool
    detail
    state
  }
`;

void graphql`
  fragment tutorApiTurn on TutorTurn {
    id
    chatId
    question
    answer
    status
    error
    truncated
    steps {
      ...tutorApiStep @relay(mask: false)
    }
    citations {
      ...tutorApiCitation @relay(mask: false)
    }
  }
`;

export const chatQuery = graphql`
  query tutorApiChatQuery($id: UUID!) {
    tutorChat(id: $id) {
      id
      courseId
      turns {
        ...tutorApiTurn @relay(mask: false)
      }
    }
  }
`;

/** To find out where the tutor is still answering. */
export const runningTurnsQuery = graphql`
  query tutorApiRunningTurnsQuery {
    tutorChats(first: 10) {
      id
      courseId
      title
      turns {
        id
        status
      }
    }
  }
`;

export const startTurnMutation = graphql`
  mutation tutorApiStartTurnMutation($input: StartTutorTurnInput!) {
    startTutorTurn(input: $input) {
      ...tutorApiTurn @relay(mask: false)
    }
  }
`;

export const stopTurnMutation = graphql`
  mutation tutorApiStopTurnMutation($turnId: UUID!) {
    stopTutorTurn(turnId: $turnId) {
      ...tutorApiTurn @relay(mask: false)
    }
  }
`;

export const turnSubscription = graphql`
  subscription tutorApiTurnSubscription($turnId: UUID!) {
    tutorTurn(turnId: $turnId) {
      __typename
      ... on TutorTurnSnapshot {
        seq
        text
        turn {
          ...tutorApiTurn @relay(mask: false)
        }
      }
      ... on TutorTextDelta {
        seq
        text
      }
      ... on TutorTextReset {
        seq
      }
      ... on TutorStepChanged {
        seq
        step {
          ...tutorApiStep @relay(mask: false)
        }
      }
      ... on TutorTurnFinished {
        seq
        turn {
          ...tutorApiTurn @relay(mask: false)
        }
      }
      ... on TutorCitationsChecked {
        seq
        citations {
          ...tutorApiCitation @relay(mask: false)
        }
      }
    }
  }
`;
