import { InlineRichText, RenderRichText } from "@/components/RichTextEditor";
import {
  CancelOutlined,
  CheckCircleOutlined,
  RadioButtonUncheckedOutlined,
} from "@mui/icons-material";
import { Fragment, type ReactNode } from "react";
import type { Answer } from "./answers";
import { QuestionText } from "./inputs/QuestionText";
import type {
  AssociationData,
  ClozeData,
  MultipleChoiceData,
  QuestionData,
} from "./questionData";

type ReviewProps<Q> = {
  question: Q;
  /** What the user answered; left out where lecturers see their question. */
  answer?: Answer;
  /** False if the course keeps the solutions secret. */
  hasSolution: boolean;
};

/** A question with its solution, compared with an answer if there is one. */
export function QuestionReview({
  question,
  answer,
  hasSolution,
  isCorrect = false,
}: ReviewProps<QuestionData> & { isCorrect?: boolean }) {
  switch (question.type) {
    case "MULTIPLE_CHOICE":
      return (
        <MultipleChoiceReview
          question={question}
          answer={answer}
          hasSolution={hasSolution}
        />
      );
    case "CLOZE":
      return (
        <ClozeReview
          question={question}
          answer={answer}
          hasSolution={hasSolution}
        />
      );
    case "ASSOCIATION":
      return (
        <AssociationReview
          question={question}
          answer={answer}
          hasSolution={hasSolution}
        />
      );
    case "EXACT_ANSWER":
      return (
        <TextReview
          text={question.text}
          given={answer && (answer.text ?? "")}
          solution={hasSolution && question.correctAnswers.join(" or ")}
          note={question.caseSensitive ? "Case-sensitive" : undefined}
          feedback={isCorrect ? null : question.feedback}
        />
      );
    case "NUMERIC":
      return (
        <TextReview
          text={question.text}
          given={answer && (answer.text ?? "")}
          solution={hasSolution && String(question.correctAnswer)}
          note={hasSolution ? `Tolerance ±${question.tolerance}` : undefined}
          feedback={isCorrect ? null : question.feedback}
        />
      );
    case "SELF_ASSESSMENT":
      return (
        <TextReview
          text={question.text}
          given={answer && (answer.text ?? "")}
          solution={<RenderRichText value={question.solutionSuggestion} />}
          solutionLabel="Sample solution"
          feedback={null}
        />
      );
  }
}

function MultipleChoiceReview({
  question,
  answer,
  hasSolution,
}: ReviewProps<MultipleChoiceData>) {
  const selected = answer?.selectedAnswerIds ?? [];
  return (
    <div className="flex flex-col gap-3">
      <QuestionText value={question.text} />
      <ul className="flex flex-col gap-2">
        {question.answers.map((option) => {
          const isSelected = selected.includes(option.id);
          const isRight = hasSolution && option.correct;
          const isWrongChoice = hasSolution && isSelected && !option.correct;
          return (
            <li key={option.id} className="flex gap-2">
              {isRight ? (
                <CheckCircleOutlined
                  color="success"
                  titleAccess="Right answer"
                />
              ) : isWrongChoice ? (
                <CancelOutlined color="error" titleAccess="Wrong answer" />
              ) : (
                <RadioButtonUncheckedOutlined className="text-fg-subtle" />
              )}
              <div className="min-w-0 grow">
                <RenderRichText value={option.text} />
                {isSelected && (
                  <div className="text-[13px] font-medium">Your choice</div>
                )}
                {(isSelected || !answer) && (
                  <Feedback value={option.feedback} />
                )}
              </div>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

function ClozeReview({
  question,
  answer,
  hasSolution,
}: ReviewProps<ClozeData>) {
  const blanks = question.elements.flatMap((element, index) =>
    element.kind === "blank"
      ? [
          {
            ...element,
            index,
            isWrong:
              hasSolution &&
              answer !== undefined &&
              answer.blanks?.[index]?.trim() !== element.correctAnswer.trim(),
          },
        ]
      : [],
  );

  return (
    <div className="flex flex-col gap-3">
      <div className="text-base/8 wrap-anywhere">
        {question.elements.map((element, i) => {
          if (element.kind === "text") {
            return (
              <Fragment key={i}>
                <InlineRichText value={element.text} />
              </Fragment>
            );
          }
          const given = answer?.blanks?.[i];
          const blank = blanks.find(({ index }) => index === i);
          return (
            <span key={i}>
              {answer && (!hasSolution || blank?.isWrong) && (
                <Given isWrong={hasSolution}>{given || "nothing"}</Given>
              )}
              {hasSolution && <Solution>{element.correctAnswer}</Solution>}
            </span>
          );
        })}
      </div>
      {!answer && question.wrongAnswers.length > 0 && (
        <p className="text-sm text-fg-muted">
          Wrong answers in the list: {question.wrongAnswers.join(", ")}
        </p>
      )}
      {!answer && !question.showBlanksList && (
        <p className="text-sm text-fg-muted">The answers have to be typed.</p>
      )}
      {blanks.map((blank, i) =>
        blank.feedback && (blank.isWrong || !answer) ? (
          <Feedback key={i} label={`Blank ${i + 1}`} value={blank.feedback} />
        ) : null,
      )}
    </div>
  );
}

function AssociationReview({
  question,
  answer,
  hasSolution,
}: ReviewProps<AssociationData>) {
  const rows = hasSolution
    ? question.pairs
    : question.leftSide.map((left) => ({ left, right: null, feedback: null }));

  return (
    <div className="flex flex-col gap-3">
      <QuestionText value={question.text} />
      <ul className="flex flex-col gap-2">
        {rows.map(({ left, right, feedback }) => {
          const given = answer?.associations?.[left];
          const isWrong = answer !== undefined && given !== right;
          return (
            <li
              key={left}
              className="grid grid-cols-1 gap-x-4 gap-y-1 rounded-box border border-line p-3 sm:grid-cols-2"
            >
              <RenderRichText value={left} />
              <div className="flex min-w-0 flex-col gap-1">
                {answer && (!hasSolution || isWrong) && (
                  <div className="flex gap-2">
                    {hasSolution && (
                      <CancelOutlined color="error" titleAccess="Wrong match" />
                    )}
                    {given ? (
                      <RenderRichText value={given} />
                    ) : (
                      <span className="text-fg-muted">No match chosen</span>
                    )}
                  </div>
                )}
                {right !== null && (
                  <div className="flex gap-2">
                    <CheckCircleOutlined
                      color="success"
                      titleAccess="Right match"
                    />
                    <RenderRichText value={right} />
                  </div>
                )}
                {(isWrong || !answer) && <Feedback value={feedback} />}
              </div>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

function TextReview({
  text,
  given,
  solution,
  solutionLabel = "Right answer",
  note,
  feedback,
}: {
  text: string;
  given: string | undefined;
  solution: ReactNode;
  solutionLabel?: string;
  note?: string;
  feedback: string | null;
}) {
  return (
    <div className="flex flex-col gap-3">
      <QuestionText value={text} />
      <dl className="flex flex-col gap-2 wrap-anywhere">
        {given !== undefined && (
          <div>
            <dt className="text-[13px] text-fg-muted">Your answer</dt>
            <dd className="whitespace-pre-wrap">{given || "None"}</dd>
          </div>
        )}
        {solution && (
          <div>
            <dt className="text-[13px] text-fg-muted">{solutionLabel}</dt>
            <dd>{solution}</dd>
          </div>
        )}
      </dl>
      {note && <p className="text-sm text-fg-muted">{note}</p>}
      <Feedback value={feedback} />
    </div>
  );
}

function Given({
  isWrong,
  children,
}: {
  isWrong: boolean;
  children: ReactNode;
}) {
  return (
    <span
      className={`mx-1 rounded-sm px-1.5 py-0.5 ${
        isWrong ? "bg-error-soft line-through" : "bg-surface-muted"
      }`}
    >
      {isWrong && <span className="sr-only">Your wrong answer: </span>}
      {children}
    </span>
  );
}

function Solution({ children }: { children: ReactNode }) {
  return (
    <span className="mx-1 rounded-sm bg-success-soft px-1.5 py-0.5 font-medium">
      <span className="sr-only">Right answer: </span>
      {children}
    </span>
  );
}

function Feedback({
  value,
  label = "Feedback",
}: {
  value: string | null;
  label?: string;
}) {
  if (!value) return null;
  return (
    <div className="text-sm text-fg-muted">
      <span className="font-medium">{label}: </span>
      <InlineRichText value={value} />
    </div>
  );
}
