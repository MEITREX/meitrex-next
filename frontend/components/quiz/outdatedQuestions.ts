import { hasErrorCode } from "@/src/request";

/**
 * Says why a request no longer fits the questions on the server, so that
 * they have to be loaded again; null for all other errors.
 */
export function outdatedQuestionsText(error: unknown): string | null {
  if (hasErrorCode(error, "QUESTIONS_NOT_LOADED")) {
    return "This round is already over, for example because you submitted it in another tab.";
  }
  if (hasErrorCode(error, "QUESTION_NOT_SELECTED")) {
    return "Other questions have been selected for you in the meantime.";
  }
  // A lecturer has deleted a question.
  if (hasErrorCode(error, "NOT_FOUND")) {
    return "The questions of this quiz have been changed in the meantime.";
  }
  return null;
}
