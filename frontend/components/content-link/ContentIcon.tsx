import { LockOutlined } from "@mui/icons-material";
import type { ContentKind } from "./contentKind";

const colours = {
  media: "bg-media-soft text-media",
  quiz: "bg-quiz-soft text-quiz",
  assignment: "bg-assignment-soft text-assignment",
  flashcards: "bg-flashcards-soft text-flashcards",
};

/** Symbol of a content in its colour; the ring around it is green once done. */
export function ContentIcon({
  kind,
  isDone = false,
  isLocked = false,
  small = false,
}: {
  kind: ContentKind;
  isDone?: boolean;
  isLocked?: boolean;
  small?: boolean;
}) {
  const Icon = isLocked ? LockOutlined : kind.icon;
  return (
    <span
      aria-hidden
      className={`flex flex-none items-center justify-center rounded-full ${
        small ? "size-10 border-3" : "size-12 border-4"
      } ${isDone ? "border-success-light" : "border-line-strong"}`}
    >
      <span
        className={`flex items-center justify-center rounded-full ${
          small ? "size-7" : "size-9"
        } ${isLocked ? "bg-surface-muted text-fg-muted" : colours[kind.type]}`}
      >
        <Icon sx={{ fontSize: small ? 18 : 22 }} />
      </span>
    </span>
  );
}
