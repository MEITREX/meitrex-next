import type { StudentFlashcard$key } from "@/__generated__/StudentFlashcard.graphql";
import type { StudentFlashcardSetLogProgressMutation } from "@/__generated__/StudentFlashcardSetLogProgressMutation.graphql";
import { CheckCircleOutlined } from "@mui/icons-material";
import { Alert, Button, LinearProgress } from "@mui/material";
import { useEffect, useEffectEvent, useRef, useState } from "react";
import { graphql, useMutation } from "react-relay";
import { errorText } from "@/src/request";
import { StudyMaterialButton, StudyMaterialDrawer } from "./quiz/StudyMaterial";
import { StudentFlashcard } from "./StudentFlashcard";
import { EmptyState } from "./ui/EmptyState";

export type FlashcardData = {
  id: string;
  _flashcard: StudentFlashcard$key;
};

/**
 * Learning with cards: recall, turn the card over, say whether you knew it.
 * Every answer is stored at once, so nothing is lost by stopping early.
 */
export function StudentFlashcardSet({
  flashcards,
  courseId,
}: {
  /** At least one card. */
  flashcards: FlashcardData[];
  courseId: string;
}) {
  const [currentIndex, setCurrentIndex] = useState(0);
  const [isTurned, setTurned] = useState(false);
  const [knownCount, setKnownCount] = useState(0);
  const [error, setError] = useState<string | null>(null);

  const [logLearned, isLogging] =
    useMutation<StudentFlashcardSetLogProgressMutation>(graphql`
      mutation StudentFlashcardSetLogProgressMutation(
        $input: LogFlashcardLearnedInput!
      ) {
        logFlashcardLearned(input: $input) {
          success
        }
      }
    `);

  const flashcard = flashcards[currentIndex];

  function answer(successful: boolean) {
    if (!flashcard || isLogging) return;
    setError(null);
    logLearned({
      variables: { input: { flashcardId: flashcard.id, successful } },
      onCompleted() {
        if (successful) setKnownCount((count) => count + 1);
        setTurned(false);
        setCurrentIndex((index) => index + 1);
      },
      onError: (error) => setError(errorText(error)),
    });
  }

  const onKeyDown = useEffectEvent((event: KeyboardEvent) => {
    if (!flashcard || event.repeat || event.ctrlKey || event.metaKey) return;
    if (event.altKey || !(event.target instanceof Element)) return;
    // Not while the user types or a dialog is open.
    const ignored = "input, textarea, select, [role=presentation]";
    if (event.target.closest(ignored)) return;

    if (!isTurned) {
      const isOnControl = event.target.closest("a, button");
      if ((event.key === " " || event.key === "Enter") && !isOnControl) {
        event.preventDefault();
        setTurned(true);
      }
    } else if (event.key === "1" || event.key === "2") {
      event.preventDefault();
      answer(event.key === "2");
    }
  });
  useEffect(() => {
    const listener = (event: KeyboardEvent) => onKeyDown(event);
    document.addEventListener("keydown", listener);
    return () => document.removeEventListener("keydown", listener);
  }, []);

  // Read out the next card and keep the keyboard focus on the page.
  const headingRef = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    if (currentIndex > 0) headingRef.current?.focus();
  }, [currentIndex]);

  if (!flashcard) {
    return (
      <EmptyState
        title="All cards done"
        icon={<CheckCircleOutlined color="success" />}
        // A full page load, because the progress of the course changed.
        action={
          <Button variant="contained" href={`/courses/${courseId}`}>
            Back to the course
          </Button>
        }
      >
        You knew {knownCount} of {flashcards.length}{" "}
        {flashcards.length === 1 ? "card" : "cards"}.
        {knownCount < flashcards.length && " The others come back sooner."}
      </EmptyState>
    );
  }

  return (
    <div className="flex max-w-3xl flex-col gap-5">
      <StudyMaterialDrawer />
      <div>
        <h2
          ref={headingRef}
          tabIndex={-1}
          className="mb-2 text-[19px]/6 font-medium outline-hidden"
        >
          Card {currentIndex + 1} of {flashcards.length}
        </h2>
        <LinearProgress
          variant="determinate"
          aria-label="Finished cards"
          value={(currentIndex / flashcards.length) * 100}
        />
      </div>

      <StudentFlashcard
        key={flashcard.id}
        _flashcard={flashcard._flashcard}
        isTurned={isTurned}
        onTurn={() => setTurned(true)}
      />

      {error && (
        <Alert severity="error" onClose={() => setError(null)}>
          {error}
        </Alert>
      )}

      {isTurned && (
        <div className="flex flex-col gap-3">
          <div className="grid grid-cols-2 gap-2 sm:flex">
            <Button
              variant="outlined"
              disabled={isLogging}
              onClick={() => answer(false)}
            >
              Not yet
            </Button>
            <Button
              variant="contained"
              disabled={isLogging}
              onClick={() => answer(true)}
            >
              I knew it
            </Button>
          </div>
          <StudyMaterialButton segmentId={flashcard.id} />
        </div>
      )}
      <p className="text-[13px] text-fg-muted max-wide:hidden">
        Keys: Space turns the card over, 1 is &quot;Not yet&quot;, 2 is &quot;I
        knew it&quot;.
      </p>
    </div>
  );
}
