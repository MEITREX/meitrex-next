import { QuestionCardRemoveMutation } from "@/__generated__/QuestionCardRemoveMutation.graphql";
import { QuestionCardSwitchMutation } from "@/__generated__/QuestionCardSwitchMutation.graphql";
import ItemFormSectionPreview from "@/components/form-sections/item/ItemFormSectionPreview";
import { RenderRichText } from "@/components/RichTextEditor";
import { Card } from "@/components/ui/Card";
import { useConfirmation } from "@/src/useConfirmation";
import {
  DeleteOutlined,
  EditOutlined,
  KeyboardArrowDown,
  KeyboardArrowUp,
} from "@mui/icons-material";
import { IconButton } from "@mui/material";
import { useEffect, useRef } from "react";
import { graphql, useMutation } from "react-relay";
import { neighbourOfFocused } from "./neighbourOfFocused";
import { QUESTION_KIND_LABELS, type QuestionData } from "./questionData";
import { QuestionReview } from "./QuestionReview";

/** A question of the pool as lecturers see it, with its solution. */
export function QuestionCard({
  question,
  position,
  previous,
  next,
  assessmentId,
  isReloading,
  onEdit,
  onChanged,
  onError,
}: {
  question: QuestionData;
  /** Starts at 1. */
  position: number;
  previous: QuestionData | undefined;
  next: QuestionData | undefined;
  assessmentId: string;
  /** The numbers may be outdated, so nothing can be moved or deleted. */
  isReloading: boolean;
  onEdit: () => void;
  onChanged: () => void;
  onError: (error: unknown) => void;
}) {
  const confirm = useConfirmation();
  const [removeQuestion, isRemoving] = useMutation<QuestionCardRemoveMutation>(
    graphql`
      mutation QuestionCardRemoveMutation($assessmentId: UUID!, $number: Int!) {
        mutateQuiz(assessmentId: $assessmentId) {
          removeQuestion(number: $number) {
            assessmentId
          }
        }
      }
    `,
  );
  const [switchQuestions, isSwitching] =
    useMutation<QuestionCardSwitchMutation>(graphql`
      mutation QuestionCardSwitchMutation(
        $assessmentId: UUID!
        $first: Int!
        $second: Int!
      ) {
        mutateQuiz(assessmentId: $assessmentId) {
          switchQuestions(firstNumber: $first, secondNumber: $second) {
            assessmentId
          }
        }
      }
    `);
  const isBusy = isRemoving || isSwitching || isReloading;

  async function remove() {
    const isConfirmed = await confirm({
      title: `Delete question ${position}?`,
      message: "This cannot be undone.",
      confirmText: "Delete",
      severity: "error",
    });
    if (!isConfirmed) return;
    const neighbour = neighbourOfFocused();
    removeQuestion({
      variables: { assessmentId, number: question.number },
      onCompleted() {
        neighbour?.focus();
        onChanged();
      },
      onError,
    });
  }

  // Moving the card in the page takes the focus away from its button. The
  // buttons are not disabled meanwhile, which would do the same.
  const movedWith = useRef<HTMLButtonElement | null>(null);
  useEffect(() => {
    const button = movedWith.current;
    movedWith.current = null;
    if (!button) return;
    const other = button.parentElement?.querySelector<HTMLButtonElement>(
      "button:not(:disabled)",
    );
    (button.disabled ? other : button)?.focus();
  }, [position]);

  function switchWith(
    other: QuestionData | undefined,
    button: HTMLButtonElement,
  ) {
    if (!other || isBusy) return;
    movedWith.current = button;
    switchQuestions({
      variables: {
        assessmentId,
        first: question.number,
        second: other.number,
      },
      onCompleted: onChanged,
      onError,
    });
  }

  return (
    <Card
      as="li"
      tabIndex={-1}
      aria-label={`Question ${position}`}
      aria-busy={isBusy}
      className="flex flex-col gap-4"
    >
      <div className="flex items-center justify-between gap-2">
        <h2 className="flex min-w-0 flex-col text-base font-medium sm:flex-row sm:items-baseline sm:gap-2">
          Question {position}
          <span className="text-[13px] font-normal text-fg-muted">
            {QUESTION_KIND_LABELS[question.type]}
          </span>
        </h2>
        <div className="-mr-2 flex shrink-0">
          <IconButton
            aria-label={`Move question ${position} up`}
            disabled={!previous}
            aria-disabled={isBusy}
            onClick={(event) => switchWith(previous, event.currentTarget)}
          >
            <KeyboardArrowUp />
          </IconButton>
          <IconButton
            aria-label={`Move question ${position} down`}
            disabled={!next}
            aria-disabled={isBusy}
            onClick={(event) => switchWith(next, event.currentTarget)}
          >
            <KeyboardArrowDown />
          </IconButton>
          <IconButton
            aria-label={`Edit question ${position}`}
            disabled={isBusy}
            onClick={onEdit}
          >
            <EditOutlined />
          </IconButton>
          <IconButton
            aria-label={`Delete question ${position}`}
            disabled={isBusy}
            onClick={remove}
          >
            <DeleteOutlined />
          </IconButton>
        </div>
      </div>
      <QuestionReview question={question} hasSolution />
      {question.hint && (
        <div className="text-sm text-fg-muted">
          <h3 className="font-medium">Hint</h3>
          <RenderRichText value={question.hint} />
        </div>
      )}
      <ItemFormSectionPreview item={question.item} />
    </Card>
  );
}
