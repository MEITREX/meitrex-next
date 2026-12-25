import { QuestionHintMutation } from "@/__generated__/QuestionHintMutation.graphql";
import { RenderRichText } from "@/components/RichTextEditor";
import { LightbulbOutlined } from "@mui/icons-material";
import { Alert, Button } from "@mui/material";
import { useState } from "react";
import { graphql, useMutation } from "react-relay";
import { errorText } from "@/src/request";
import { outdatedQuestionsText } from "./outdatedQuestions";
import type { QuestionData } from "./questionData";
import { useFocusWhenShown } from "./useFocusWhenShown";

/** Sent by the server when the AI could not find a hint. */
const NO_HINT = "No hint available.";

/**
 * The lecturer's hint, or one from the AI if the lecturer wrote none. Opening
 * a hint is counted in the result.
 */
export function QuestionHint({
  question,
  openedHint,
  canGenerate,
  onOpen,
  onOutdated,
}: {
  question: QuestionData;
  /** Undefined until the hint is opened; the text if the AI wrote it. */
  openedHint: string | undefined;
  canGenerate: boolean;
  onOpen: (generatedText: string) => void;
  /** The server does not know this question as one of the current round. */
  onOutdated: (reason: string) => void;
}) {
  const [message, setMessage] = useState<string | null>(null);
  const [generateHint, isGenerating] = useMutation<QuestionHintMutation>(
    graphql`
      mutation QuestionHintMutation($questionId: UUID!) {
        generateHint(questionId: $questionId) {
          hint
        }
      }
    `,
  );

  const hintRef = useFocusWhenShown<HTMLDivElement>(openedHint !== undefined);

  if (openedHint !== undefined) {
    return (
      <div
        ref={hintRef}
        tabIndex={-1}
        role="status"
        className="rounded-box bg-primary-soft p-4 outline-hidden"
      >
        <h3 className="mb-1 flex items-center gap-1.5 text-sm font-medium">
          <LightbulbOutlined fontSize="small" />
          {question.hint ? "Hint" : "Hint from the AI"}
        </h3>
        {question.hint ? (
          <RenderRichText value={question.hint} />
        ) : (
          <p className="wrap-anywhere whitespace-pre-wrap">{openedHint}</p>
        )}
      </div>
    );
  }

  if (!question.hint && !canGenerate) return null;

  function open() {
    if (question.hint) {
      onOpen("");
      return;
    }
    setMessage(null);
    generateHint({
      variables: { questionId: question.id },
      onCompleted({ generateHint: { hint } }) {
        if (hint === NO_HINT) {
          setMessage("The AI has no hint for this question.");
        } else {
          onOpen(hint);
        }
      },
      onError(error) {
        const reason = outdatedQuestionsText(error);
        if (reason) onOutdated(reason);
        else setMessage(errorText(error));
      },
    });
  }

  return (
    <div className="flex flex-col items-start gap-2">
      <Button
        startIcon={<LightbulbOutlined />}
        loading={isGenerating}
        loadingPosition="start"
        onClick={open}
        // the icon lines up with the text above
        sx={{ ml: -1.5 }}
      >
        {question.hint ? "Show a hint" : "Ask the AI for a hint"}
      </Button>
      {message && <Alert severity="info">{message}</Alert>}
    </div>
  );
}
