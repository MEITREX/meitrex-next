import type { useSaveQuestionAddAssociationMutation } from "@/__generated__/useSaveQuestionAddAssociationMutation.graphql";
import type { useSaveQuestionAddClozeMutation } from "@/__generated__/useSaveQuestionAddClozeMutation.graphql";
import type { useSaveQuestionAddExactAnswerMutation } from "@/__generated__/useSaveQuestionAddExactAnswerMutation.graphql";
import type { useSaveQuestionAddMultipleChoiceMutation } from "@/__generated__/useSaveQuestionAddMultipleChoiceMutation.graphql";
import type { useSaveQuestionAddNumericMutation } from "@/__generated__/useSaveQuestionAddNumericMutation.graphql";
import type { useSaveQuestionAddSelfAssessmentMutation } from "@/__generated__/useSaveQuestionAddSelfAssessmentMutation.graphql";
import type { useSaveQuestionUpdateAssociationMutation } from "@/__generated__/useSaveQuestionUpdateAssociationMutation.graphql";
import type { useSaveQuestionUpdateClozeMutation } from "@/__generated__/useSaveQuestionUpdateClozeMutation.graphql";
import type { useSaveQuestionUpdateExactAnswerMutation } from "@/__generated__/useSaveQuestionUpdateExactAnswerMutation.graphql";
import type { useSaveQuestionUpdateMultipleChoiceMutation } from "@/__generated__/useSaveQuestionUpdateMultipleChoiceMutation.graphql";
import type { useSaveQuestionUpdateNumericMutation } from "@/__generated__/useSaveQuestionUpdateNumericMutation.graphql";
import type { useSaveQuestionUpdateSelfAssessmentMutation } from "@/__generated__/useSaveQuestionUpdateSelfAssessmentMutation.graphql";
import type { CreateItem } from "@/components/form-sections/item/ItemFormSection";
import { useCallback } from "react";
import { commitMutation, graphql, useRelayEnvironment } from "react-relay";
import type { GraphQLTaggedNode, MutationParameters } from "relay-runtime";
import { type QuestionDraft, questionInput } from "./drafts";

const addMultipleChoiceQuestion = graphql`
  mutation useSaveQuestionAddMultipleChoiceMutation(
    $assessmentId: UUID!
    $question: CreateMultipleChoiceQuestionInputWithoutItem!
    $item: CreateItemInput!
  ) {
    mutateQuiz(assessmentId: $assessmentId) {
      addMultipleChoiceQuestion(
        assessmentId: $assessmentId
        questionInput: $question
        item: $item
      ) {
        assessmentId
      }
    }
  }
`;

const updateMultipleChoiceQuestion = graphql`
  mutation useSaveQuestionUpdateMultipleChoiceMutation(
    $assessmentId: UUID!
    $question: UpdateMultipleChoiceQuestionInput!
    $item: ItemInput!
  ) {
    mutateQuiz(assessmentId: $assessmentId) {
      updateMultipleChoiceQuestion(
        assessmentId: $assessmentId
        questionInput: $question
        item: $item
      ) {
        assessmentId
      }
    }
  }
`;

const addClozeQuestion = graphql`
  mutation useSaveQuestionAddClozeMutation(
    $assessmentId: UUID!
    $question: CreateClozeQuestionInputWithoutItem!
    $item: CreateItemInput!
  ) {
    mutateQuiz(assessmentId: $assessmentId) {
      addClozeQuestion(
        assessmentId: $assessmentId
        questionInput: $question
        item: $item
      ) {
        assessmentId
      }
    }
  }
`;

const updateClozeQuestion = graphql`
  mutation useSaveQuestionUpdateClozeMutation(
    $assessmentId: UUID!
    $question: UpdateClozeQuestionInput!
    $item: ItemInput!
  ) {
    mutateQuiz(assessmentId: $assessmentId) {
      updateClozeQuestion(
        assessmentId: $assessmentId
        questionInput: $question
        item: $item
      ) {
        assessmentId
      }
    }
  }
`;

const addAssociationQuestion = graphql`
  mutation useSaveQuestionAddAssociationMutation(
    $assessmentId: UUID!
    $question: CreateAssociationQuestionInputWithoutItem!
    $item: CreateItemInput!
  ) {
    mutateQuiz(assessmentId: $assessmentId) {
      addAssociationQuestion(
        assessmentId: $assessmentId
        questionInput: $question
        item: $item
      ) {
        assessmentId
      }
    }
  }
`;

const updateAssociationQuestion = graphql`
  mutation useSaveQuestionUpdateAssociationMutation(
    $assessmentId: UUID!
    $question: UpdateAssociationQuestionInput!
    $item: ItemInput!
  ) {
    mutateQuiz(assessmentId: $assessmentId) {
      updateAssociationQuestion(
        assessmentId: $assessmentId
        questionInput: $question
        item: $item
      ) {
        assessmentId
      }
    }
  }
`;

const addExactAnswerQuestion = graphql`
  mutation useSaveQuestionAddExactAnswerMutation(
    $assessmentId: UUID!
    $question: CreateExactAnswerQuestionInputWithoutItem!
    $item: CreateItemInput!
  ) {
    mutateQuiz(assessmentId: $assessmentId) {
      addExactAnswerQuestion(
        assessmentId: $assessmentId
        questionInput: $question
        item: $item
      ) {
        assessmentId
      }
    }
  }
`;

const updateExactAnswerQuestion = graphql`
  mutation useSaveQuestionUpdateExactAnswerMutation(
    $assessmentId: UUID!
    $question: UpdateExactAnswerQuestionInput!
    $item: ItemInput!
  ) {
    mutateQuiz(assessmentId: $assessmentId) {
      updateExactAnswerQuestion(
        assessmentId: $assessmentId
        questionInput: $question
        item: $item
      ) {
        assessmentId
      }
    }
  }
`;

const addNumericQuestion = graphql`
  mutation useSaveQuestionAddNumericMutation(
    $assessmentId: UUID!
    $question: CreateNumericQuestionInputWithoutItem!
    $item: CreateItemInput!
  ) {
    mutateQuiz(assessmentId: $assessmentId) {
      addNumericQuestion(
        assessmentId: $assessmentId
        questionInput: $question
        item: $item
      ) {
        assessmentId
      }
    }
  }
`;

const updateNumericQuestion = graphql`
  mutation useSaveQuestionUpdateNumericMutation(
    $assessmentId: UUID!
    $question: UpdateNumericQuestionInput!
    $item: ItemInput!
  ) {
    mutateQuiz(assessmentId: $assessmentId) {
      updateNumericQuestion(
        assessmentId: $assessmentId
        questionInput: $question
        item: $item
      ) {
        assessmentId
      }
    }
  }
`;

const addSelfAssessmentQuestion = graphql`
  mutation useSaveQuestionAddSelfAssessmentMutation(
    $assessmentId: UUID!
    $question: CreateSelfAssessmentQuestionInputWithoutItem!
    $item: CreateItemInput!
  ) {
    mutateQuiz(assessmentId: $assessmentId) {
      addSelfAssessmentQuestion(
        assessmentId: $assessmentId
        questionInput: $question
        item: $item
      ) {
        assessmentId
      }
    }
  }
`;

const updateSelfAssessmentQuestion = graphql`
  mutation useSaveQuestionUpdateSelfAssessmentMutation(
    $assessmentId: UUID!
    $question: UpdateSelfAssessmentQuestionInput!
    $item: ItemInput!
  ) {
    mutateQuiz(assessmentId: $assessmentId) {
      updateSelfAssessmentQuestion(
        assessmentId: $assessmentId
        questionInput: $question
        item: $item
      ) {
        assessmentId
      }
    }
  }
`;

/**
 * Returns a function that adds a question, or updates the one with `itemId`.
 * The mutations return no questions, so load the quiz again afterwards.
 */
export function useSaveQuestion(assessmentId: string) {
  const environment = useRelayEnvironment();

  return useCallback(
    (
      draft: QuestionDraft,
      item: CreateItem,
      itemId: string | null,
    ): Promise<void> => {
      const run = <T extends MutationParameters>(
        mutation: GraphQLTaggedNode,
        variables: T["variables"],
      ) =>
        new Promise<void>((resolve, reject) => {
          commitMutation<T>(environment, {
            mutation,
            variables,
            onCompleted: () => resolve(),
            onError: reject,
          });
        });

      switch (draft.type) {
        case "MULTIPLE_CHOICE": {
          const question = questionInput[draft.type](draft);
          return itemId === null
            ? run<useSaveQuestionAddMultipleChoiceMutation>(
                addMultipleChoiceQuestion,
                {
                  assessmentId,
                  question,
                  item,
                },
              )
            : run<useSaveQuestionUpdateMultipleChoiceMutation>(
                updateMultipleChoiceQuestion,
                { assessmentId, question: { ...question, itemId }, item },
              );
        }
        case "CLOZE": {
          const question = questionInput[draft.type](draft);
          return itemId === null
            ? run<useSaveQuestionAddClozeMutation>(addClozeQuestion, {
                assessmentId,
                question,
                item,
              })
            : run<useSaveQuestionUpdateClozeMutation>(updateClozeQuestion, {
                assessmentId,
                question: { ...question, itemId },
                item,
              });
        }
        case "ASSOCIATION": {
          const question = questionInput[draft.type](draft);
          return itemId === null
            ? run<useSaveQuestionAddAssociationMutation>(
                addAssociationQuestion,
                {
                  assessmentId,
                  question,
                  item,
                },
              )
            : run<useSaveQuestionUpdateAssociationMutation>(
                updateAssociationQuestion,
                { assessmentId, question: { ...question, itemId }, item },
              );
        }
        case "EXACT_ANSWER": {
          const question = questionInput[draft.type](draft);
          return itemId === null
            ? run<useSaveQuestionAddExactAnswerMutation>(
                addExactAnswerQuestion,
                {
                  assessmentId,
                  question,
                  item,
                },
              )
            : run<useSaveQuestionUpdateExactAnswerMutation>(
                updateExactAnswerQuestion,
                { assessmentId, question: { ...question, itemId }, item },
              );
        }
        case "NUMERIC": {
          const question = questionInput[draft.type](draft);
          return itemId === null
            ? run<useSaveQuestionAddNumericMutation>(addNumericQuestion, {
                assessmentId,
                question,
                item,
              })
            : run<useSaveQuestionUpdateNumericMutation>(updateNumericQuestion, {
                assessmentId,
                question: { ...question, itemId },
                item,
              });
        }
        case "SELF_ASSESSMENT": {
          const question = questionInput[draft.type](draft);
          return itemId === null
            ? run<useSaveQuestionAddSelfAssessmentMutation>(
                addSelfAssessmentQuestion,
                {
                  assessmentId,
                  question,
                  item,
                },
              )
            : run<useSaveQuestionUpdateSelfAssessmentMutation>(
                updateSelfAssessmentQuestion,
                { assessmentId, question: { ...question, itemId }, item },
              );
        }
      }
    },
    [assessmentId, environment],
  );
}
