import { ErrorState } from "@/components/ui/ErrorState";
import { LoadingState } from "@/components/ui/LoadingState";
import { useIsWide } from "@/src/useIsWide";
import { type OpenChat, useAITutorStore } from "@/stores/aiTutorStore";
import { ArrowDownward, SendOutlined, Stop } from "@mui/icons-material";
import { Alert, Button, TextField } from "@mui/material";
import {
  type KeyboardEvent,
  type ReactNode,
  useEffect,
  useEffectEvent,
  useLayoutEffect,
  useRef,
  useState,
} from "react";
import { TutorTurn } from "./TutorTurn";
import { type AskProblem, useTutorChat } from "./useTutorChat";

const MAX_LENGTH = 8000;

const STARTERS = [
  "What should I work on next?",
  "Which topics should I practise more?",
  "What can you help me with?",
];

/** The conversation with the field for the next question. */
export default function TutorChat({
  chatId,
  courseId,
  onChatChange,
  onOpenChat,
  onNavigate,
}: {
  chatId: string | null;
  courseId: string | null;
  onChatChange: (chat: OpenChat | null) => void;
  /** Shows another chat, or a new one for null. */
  onOpenChat: (chat: OpenChat | null) => void;
  /** Called when a link in the chat opens a page. */
  onNavigate?: () => void;
}) {
  const chat = useTutorChat({ chatId, courseId, onChatChange });
  const setDraft = useAITutorStore((state) => state.setDraft);

  async function ask(question: string) {
    setDraft("");
    if (!(await chat.ask(question))) setDraft(question);
  }

  const isEmpty = chat.turns.length === 0 && chat.pending === null;

  if (chat.isLoading && isEmpty) return <LoadingState />;
  if (chat.loadError) {
    return (
      <div className="p-4">
        <ErrorState message={chat.loadError.message} onRetry={chat.reload} />
      </div>
    );
  }

  return (
    <>
      <Messages content={[chat.turns, chat.text, chat.pending]}>
        {isEmpty && (
          <div className="flex flex-col gap-4">
            <p>
              Hello! I answer questions about{" "}
              {chat.courseId ? "this course" : "your courses"} and show you
              where the answer is in the material.
            </p>
            <div className="flex flex-col items-start gap-2">
              {STARTERS.map((question) => (
                <Button
                  key={question}
                  variant="outlined"
                  color="inherit"
                  onClick={() => ask(question)}
                  sx={{ textAlign: "left" }}
                >
                  {question}
                </Button>
              ))}
            </div>
          </div>
        )}
        {chat.turns.map((turn, index) => (
          <TutorTurn
            key={turn.id}
            turn={turn}
            text={turn.id === chat.followed ? chat.text : ""}
            isFollowed={turn.id === chat.followed}
            isLost={chat.lost > 0}
            courseId={chat.courseId}
            onNavigate={onNavigate}
            onAskAgain={
              index === chat.turns.length - 1 && !chat.isAnswering
                ? () => ask(turn.question)
                : undefined
            }
            onNewChat={() => {
              setDraft(turn.question);
              onOpenChat(null);
            }}
          />
        ))}
        {chat.pending !== null && (
          <>
            <Question text={chat.pending} />
            <p role="status" className="text-fg-muted">
              Sending your question…
            </p>
          </>
        )}
      </Messages>

      {chat.problem && (
        <Problem
          problem={chat.problem}
          onClose={chat.closeProblem}
          onOpenChat={onOpenChat}
        />
      )}
      <Composer
        isAnswering={chat.isAnswering}
        canStop={chat.pending === null && !chat.isStopping}
        onAsk={ask}
        onStop={chat.stop}
      />
    </>
  );
}

export function Question({ text }: { text: string }) {
  return (
    <p className="ml-12 self-end rounded-card rounded-br-sm bg-primary-soft px-3.5 py-2.5 whitespace-pre-wrap wrap-anywhere">
      {text}
    </p>
  );
}

/** Follows the newest text, until the reader scrolls up. */
function Messages({
  content,
  children,
}: {
  /** What may make the list longer. */
  content: unknown[];
  children: ReactNode;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const isFollowing = useRef(true);
  const [isAtEnd, setAtEnd] = useState(true);

  function scrollToEnd() {
    ref.current?.scrollTo({ top: ref.current.scrollHeight });
  }

  useLayoutEffect(() => {
    if (isFollowing.current) scrollToEnd();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, content);

  // The keyboard of a phone makes the list shorter.
  useEffect(() => {
    if (!ref.current) return;
    const observer = new ResizeObserver(() => {
      if (isFollowing.current) scrollToEnd();
    });
    observer.observe(ref.current);
    return () => observer.disconnect();
  }, []);

  return (
    <div className="relative flex min-h-0 grow flex-col">
      <div
        ref={ref}
        onScroll={({ currentTarget }) => {
          const { scrollHeight, scrollTop, clientHeight } = currentTarget;
          isFollowing.current = scrollHeight - scrollTop - clientHeight < 48;
          setAtEnd(isFollowing.current);
        }}
        className="flex min-h-0 grow flex-col gap-4 overflow-y-auto overscroll-contain px-4 py-4.5"
      >
        {children}
      </div>
      {!isAtEnd && (
        <button
          type="button"
          onClick={() => {
            isFollowing.current = true;
            scrollToEnd();
          }}
          className="absolute bottom-2 left-1/2 flex min-h-tap -translate-x-1/2 items-center gap-1.5 rounded-full border border-line-strong bg-surface px-4 text-sm font-medium shadow-float hover:bg-surface-hover"
        >
          <ArrowDownward fontSize="small" />
          Newest
        </button>
      )}
    </div>
  );
}

function Problem({
  problem: { error, busyChat },
  onClose,
  onOpenChat,
}: {
  problem: AskProblem;
  onClose: () => void;
  onOpenChat: (chat: OpenChat | null) => void;
}) {
  return (
    <Alert
      severity={error.code ? "warning" : "error"}
      onClose={onClose}
      sx={{ mx: 2, mb: 1, flex: "none" }}
    >
      {error.message}
      {busyChat && (
        <Button
          size="small"
          color="inherit"
          onClick={() => onOpenChat(busyChat)}
          sx={{ display: "block", mt: 0.5, textDecoration: "underline" }}
        >
          Go to “{busyChat.title ?? "the other chat"}”
        </Button>
      )}
    </Alert>
  );
}

function Composer({
  isAnswering,
  canStop,
  onAsk,
  onStop,
}: {
  isAnswering: boolean;
  canStop: boolean;
  onAsk: (question: string) => void;
  onStop: () => void;
}) {
  const draft = useAITutorStore((state) => state.draft);
  const setDraft = useAITutorStore((state) => state.setDraft);
  const question = draft.trim();
  const isWide = useIsWide();
  const field = useRef<HTMLTextAreaElement>(null);
  /** What the user typed here; other drafts come from a page or a failure. */
  const typed = useRef("");

  function focusEnd() {
    // On phones the keyboard would cover half of the chat at once.
    if (!isWide || !field.current) return;
    const { length } = field.current.value;
    field.current.focus({ preventScroll: true });
    field.current.setSelectionRange(length, length);
  }
  const handleOpened = useEffectEvent(() => {
    // A hint or feedback opens the chat without having been asked.
    if (useAITutorStore.getState().notice === null) focusEnd();
  });
  const handleDraft = useEffectEvent(() => {
    if (draft && draft !== typed.current) focusEnd();
  });
  useEffect(() => handleOpened(), []);
  useEffect(() => handleDraft(), [draft]);

  function send() {
    if (!question || isAnswering) return;
    onAsk(question);
    // The button that was pressed gives way to the one for stopping.
    focusEnd();
  }

  function handleKeyDown(event: KeyboardEvent) {
    // Enter also ends the input of a Chinese or Japanese word.
    if (
      event.key === "Enter" &&
      !event.shiftKey &&
      !event.nativeEvent.isComposing
    ) {
      event.preventDefault();
      send();
    }
  }

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        send();
      }}
      className="flex-none border-t border-line-strong px-4 pt-2.5 pb-[max(8px,env(safe-area-inset-bottom))]"
    >
      <div className="flex items-end gap-2">
        <TextField
          value={draft}
          inputRef={field}
          onChange={(event) => {
            typed.current = event.target.value;
            setDraft(event.target.value);
          }}
          onKeyDown={handleKeyDown}
          placeholder="Ask a question"
          multiline
          maxRows={5}
          fullWidth
          helperText={
            draft.length > MAX_LENGTH - 500
              ? `${draft.length} of ${MAX_LENGTH} characters`
              : undefined
          }
          slotProps={{
            htmlInput: {
              "aria-label": "Question for the tutor",
              maxLength: MAX_LENGTH,
              enterKeyHint: "send",
            },
            input: { sx: { minHeight: 48, py: 1.25 } },
          }}
        />
        {isAnswering ? (
          <Button
            variant="outlined"
            aria-label="Stop the answer"
            disabled={!canStop}
            onClick={() => {
              onStop();
              focusEnd();
            }}
            sx={{ minWidth: 48, height: 48, p: 0 }}
          >
            <Stop />
          </Button>
        ) : (
          <Button
            type="submit"
            variant="contained"
            aria-label="Send question"
            disabled={!question}
            sx={{ minWidth: 48, height: 48, p: 0 }}
          >
            <SendOutlined />
          </Button>
        )}
      </div>
      <p className="mt-1.5 text-center text-xs text-fg-subtle">
        The tutor can be wrong. Check the sources.
      </p>
    </form>
  );
}
