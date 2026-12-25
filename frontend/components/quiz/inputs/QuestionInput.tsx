import type { Answer } from "../answers";
import type { QuestionData } from "../questionData";
import { AssociationInput } from "./AssociationInput";
import { ClozeInput } from "./ClozeInput";
import { ExactAnswerInput } from "./ExactAnswerInput";
import { MultipleChoiceInput } from "./MultipleChoiceInput";
import { NumericInput } from "./NumericInput";
import { SelfAssessmentInput } from "./SelfAssessmentInput";

export type InputProps<Q> = {
  question: Q;
  answer: Answer;
  onChange: (answer: Answer) => void;
};

/** A question with the controls to answer it. */
export function QuestionInput({
  question,
  ...props
}: InputProps<QuestionData>) {
  switch (question.type) {
    case "MULTIPLE_CHOICE":
      return <MultipleChoiceInput question={question} {...props} />;
    case "CLOZE":
      return <ClozeInput question={question} {...props} />;
    case "ASSOCIATION":
      return <AssociationInput question={question} {...props} />;
    case "EXACT_ANSWER":
      return <ExactAnswerInput question={question} {...props} />;
    case "NUMERIC":
      return <NumericInput question={question} {...props} />;
    case "SELF_ASSESSMENT":
      return <SelfAssessmentInput question={question} {...props} />;
  }
}
