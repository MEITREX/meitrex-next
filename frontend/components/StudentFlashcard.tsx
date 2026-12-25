import type { StudentFlashcard$key } from "@/__generated__/StudentFlashcard.graphql";
import type { BloomLevel } from "@/src/bloomLevel";
import ItemFormSectionPreview from "@/components/form-sections/item/ItemFormSectionPreview";
import { Button } from "@mui/material";
import { useEffect, useRef } from "react";
import { graphql, useFragment } from "react-relay";
import { RenderRichText } from "./RichTextEditor";

/** One card: the question, and the answers once they are turned over. */
export function StudentFlashcard({
  _flashcard,
  isTurned,
  onTurn,
}: {
  _flashcard: StudentFlashcard$key;
  isTurned: boolean;
  onTurn: () => void;
}) {
  const flashcard = useFragment(
    graphql`
      fragment StudentFlashcard on Flashcard {
        itemId
        sides {
          isQuestion
          isAnswer
          label
          text
        }
        item {
          id
          associatedSkills {
            id
            skillName
            skillCategory
            isCustomSkill
          }
          associatedBloomLevels
        }
      }
    `,
    _flashcard,
  );

  // A side can be both, so take a question that leaves something to recall.
  const { sides } = flashcard;
  const question =
    sides.find(
      (side) =>
        side.isQuestion &&
        sides.some((other) => other !== side && other.isAnswer),
    ) ?? sides[0];
  const answers = sides.filter((side) => side !== question && side.isAnswer);

  // The button disappears when the card is turned, and the focus with it.
  const answersRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (isTurned) answersRef.current?.focus();
  }, [isTurned]);

  return (
    <div>
      <div
        // The button below does the same for keyboard and screen reader.
        onClick={isTurned ? undefined : onTurn}
        className={`flex min-h-64 flex-col items-center justify-center gap-6 rounded-card border border-line-strong p-5 text-center ${
          isTurned ? "" : "cursor-pointer hover:bg-surface-hover"
        }`}
      >
        {question && (
          <CardSide label={question.label} text={question.text} isLarge />
        )}
        {isTurned ? (
          <div
            ref={answersRef}
            tabIndex={-1}
            className="flex w-full flex-col gap-4 border-t border-line pt-5 outline-hidden"
          >
            {answers.map((side, i) => (
              <CardSide key={i} label={side.label} text={side.text} />
            ))}
          </div>
        ) : (
          <Button
            variant="contained"
            onClick={(event) => {
              event.stopPropagation();
              onTurn();
            }}
          >
            Show the {answers.length > 1 ? "answers" : "answer"}
          </Button>
        )}
      </div>
      <div className="mt-4">
        <ItemFormSectionPreview
          item={{
            associatedBloomLevels: [
              ...flashcard.item.associatedBloomLevels,
            ] as BloomLevel[],
            associatedSkills: [...flashcard.item.associatedSkills],
          }}
        />
      </div>
    </div>
  );
}

function CardSide({
  label,
  text,
  isLarge = false,
}: {
  label: string;
  text: string;
  isLarge?: boolean;
}) {
  return (
    <div className="w-full min-w-0">
      <div className="mb-1 text-[13px] text-fg-muted wrap-anywhere">
        {label}
      </div>
      <RenderRichText
        value={text}
        className={isLarge ? "text-[19px]/7" : "text-base"}
      />
    </div>
  );
}
