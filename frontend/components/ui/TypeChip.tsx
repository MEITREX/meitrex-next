import type { ReactNode } from "react";

const classes = {
  media: "bg-media-soft text-media",
  quiz: "bg-quiz-soft text-quiz",
  assignment: "bg-assignment-soft text-assignment",
  flashcards: "bg-flashcards-soft text-flashcards",
};

/** Names the type of a content: slides, video, quiz, programming exercise. */
export function TypeChip({
  type,
  children,
}: {
  type: keyof typeof classes;
  children: ReactNode;
}) {
  return (
    <span
      className={`inline-flex rounded-full px-2 py-0.5 text-xs font-medium whitespace-nowrap ${classes[type]}`}
    >
      {children}
    </span>
  );
}
