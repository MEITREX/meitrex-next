import { InlineRichText } from "@/components/RichTextEditor";
import { Fragment } from "react";
import type { ClozeData } from "../questionData";
import type { InputProps } from "./QuestionInput";

const control =
  "mx-1 my-1 inline-block min-h-tap max-w-full rounded-control border border-line-control bg-surface px-2.5 text-base text-fg wide:min-h-9 wide:text-[15px] focus:border-primary focus:outline-2 focus:outline-primary";

export function ClozeInput({
  question,
  answer,
  onChange,
}: InputProps<ClozeData>) {
  const blanks = answer.blanks ?? {};
  const setBlank = (index: number, value: string) =>
    onChange({ blanks: { ...blanks, [index]: value } });

  const blankIndexes = question.elements.flatMap((element, i) =>
    element.kind === "blank" ? [i] : [],
  );

  return (
    <div>
      <p className="mb-2 text-sm text-fg-muted">
        {question.showBlanksList
          ? "Choose what belongs in each blank."
          : "Type what belongs in each blank."}
      </p>
      <div className="text-base/8 wrap-anywhere">
        {question.elements.map((element, i) => {
          if (element.kind === "text") {
            return (
              <Fragment key={i}>
                <InlineRichText value={element.text} />
              </Fragment>
            );
          }
          const value = blanks[i] ?? "";
          const label = `Blank ${blankIndexes.indexOf(i) + 1} of ${blankIndexes.length}`;
          return question.showBlanksList ? (
            <BlankSelect
              key={i}
              label={label}
              value={value}
              options={question.options}
              used={blankIndexes
                .filter((other) => other !== i)
                .map((other) => blanks[other])}
              onChange={(option) => setBlank(i, option)}
            />
          ) : (
            <input
              key={i}
              type="text"
              aria-label={label}
              value={value}
              onChange={(event) => setBlank(i, event.target.value)}
              size={Math.min(Math.max(10, value.length + 1), 60)}
              maxLength={255}
              autoComplete="off"
              autoCapitalize="none"
              spellCheck={false}
              className={control}
            />
          );
        })}
      </div>
    </div>
  );
}

/** A native list, because phones and keyboards handle it best. */
function BlankSelect({
  label,
  value,
  options,
  used,
  onChange,
}: {
  label: string;
  value: string;
  options: string[];
  used: (string | undefined)[];
  onChange: (value: string) => void;
}) {
  const count = (list: (string | undefined)[], option: string) =>
    list.filter((other) => other === option).length;

  return (
    <select
      aria-label={label}
      value={value}
      onChange={(event) => onChange(event.target.value)}
      className={control}
    >
      <option value="">Choose …</option>
      {[...new Set(options)].map((option) => (
        <option key={option} value={option}>
          {option}
          {count(used, option) >= count(options, option) && " (used)"}
        </option>
      ))}
    </select>
  );
}
