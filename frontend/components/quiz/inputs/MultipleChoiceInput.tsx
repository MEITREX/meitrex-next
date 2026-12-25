import { RenderRichText } from "@/components/RichTextEditor";
import { Checkbox } from "@mui/material";
import { useId } from "react";
import type { MultipleChoiceData } from "../questionData";
import type { InputProps } from "./QuestionInput";
import { QuestionText } from "./QuestionText";

export function MultipleChoiceInput({
  question,
  answer,
  onChange,
}: InputProps<MultipleChoiceData>) {
  const id = useId();
  const selected = answer.selectedAnswerIds ?? [];

  const toggle = (answerId: string) =>
    onChange({
      selectedAnswerIds: selected.includes(answerId)
        ? selected.filter((other) => other !== answerId)
        : [...selected, answerId],
    });

  return (
    <div role="group" aria-labelledby={id}>
      <QuestionText id={id} value={question.text} />
      <p className="mt-3 mb-2 text-sm text-fg-muted">
        One or more answers are right.
      </p>
      <div className="flex flex-col gap-2">
        {question.answers.map((option) => {
          const isSelected = selected.includes(option.id);
          return (
            <label
              key={option.id}
              className={`flex min-h-tap cursor-pointer items-center gap-1 rounded-box border py-1 pr-4 pl-1 ${
                isSelected
                  ? "border-primary bg-primary-soft"
                  : "border-line-strong hover:bg-surface-hover"
              }`}
            >
              <Checkbox
                checked={isSelected}
                onChange={() => toggle(option.id)}
              />
              <RenderRichText value={option.text} className="grow py-1" />
            </label>
          );
        })}
      </div>
    </div>
  );
}
