import { LoadingState } from "@/components/ui/LoadingState";
import { useIsWide } from "@/src/useIsWide";
import { type OpenChat, useAITutorStore } from "@/stores/aiTutorStore";
import {
  AddCommentOutlined,
  ChevronLeft,
  Close,
  FormatListBulleted,
} from "@mui/icons-material";
import { IconButton, Tooltip } from "@mui/material";
import { Suspense, useCallback, useRef, useState } from "react";
import TutorAvatar from "./TutorAvatar";
import TutorChat from "./TutorChat";
import { TutorChatList } from "./TutorChatList";
import { TutorMarkdown } from "./TutorMarkdown";
import { useCourseTitles } from "./useCourseTitles";

type ShownChat = {
  /** Changes when another chat is shown, but not when a new one gets its id. */
  key: number;
  id: string | null;
  courseId: string | null;
};

/** Title bar of the tutor with the open chat or the list of chats below. */
export function TutorPanel({
  courseId,
  hasChat,
  onClose,
}: {
  /** The course of the page; new chats are about it. */
  courseId: string | undefined;
  /** False if there is only a hint or feedback to show. */
  hasChat: boolean;
  onClose: () => void;
}) {
  const isWide = useIsWide();
  const rememberChat = useAITutorStore((state) => state.rememberChat);
  const [isListOpen, setListOpen] = useState(false);
  const [chat, setChat] = useState<ShownChat>(() => {
    const last = useAITutorStore.getState().lastChats[courseId ?? ""];
    return {
      key: 0,
      id: last?.id ?? null,
      courseId: last ? last.courseId : (courseId ?? null),
    };
  });

  function showChat(next: OpenChat | null) {
    setChat((old) => ({
      key: old.key + 1,
      id: next?.id ?? null,
      courseId: next ? next.courseId : (courseId ?? null),
    }));
    rememberChat(courseId, next);
    setListOpen(false);
  }

  const handleChatChange = useCallback(
    (changed: OpenChat | null) => {
      setChat((old) => ({ ...old, id: changed?.id ?? null }));
      rememberChat(courseId, changed);
    },
    [rememberChat, courseId],
  );

  const isListShown = hasChat && isListOpen;
  const list = useRef<HTMLDivElement>(null);

  return (
    <>
      <header
        className={`flex min-h-16 flex-none items-center gap-2 ${
          isWide
            ? "border-b border-line pr-2 pl-4"
            : "px-2 pt-[env(safe-area-inset-top)]"
        }`}
      >
        {(!isWide || isListShown) && (
          <IconButton
            aria-label={isListShown ? "Back to the chat" : "Close tutor"}
            onClick={isListShown ? () => setListOpen(false) : onClose}
            sx={{ ml: isWide ? -1.5 : 0 }}
          >
            <ChevronLeft />
          </IconButton>
        )}
        <TutorAvatar />
        <div className="min-w-0 grow">
          <h2 id="tutor-title" className="truncate text-lg/6 font-medium">
            {isListShown ? "Your chats" : "Tutor"}
          </h2>
          {hasChat && !isListShown && (
            <Suspense fallback={null}>
              <Subject courseId={chat.courseId} />
            </Suspense>
          )}
        </div>
        {hasChat && (
          <>
            {!isListShown && (
              <Tooltip title="Your chats">
                <IconButton
                  aria-label="Your chats"
                  onClick={() => setListOpen(true)}
                >
                  <FormatListBulleted />
                </IconButton>
              </Tooltip>
            )}
            <Tooltip title="New chat">
              <IconButton aria-label="New chat" onClick={() => showChat(null)}>
                <AddCommentOutlined />
              </IconButton>
            </Tooltip>
          </>
        )}
        {isWide && (
          <IconButton aria-label="Close tutor" onClick={onClose}>
            <Close />
          </IconButton>
        )}
      </header>

      <div
        className={`flex min-h-0 grow flex-col bg-surface ${isWide ? "" : "rounded-t-sheet"}`}
      >
        <Notice />
        {isListShown ? (
          <div
            ref={list}
            tabIndex={-1}
            className="min-h-0 grow overflow-y-auto outline-none"
          >
            <Suspense fallback={<LoadingState />}>
              <TutorChatList
                openChatId={chat.id}
                onOpen={showChat}
                onDeleted={(id) => {
                  // The button that had the focus is gone with the chat.
                  list.current?.focus();
                  if (id !== chat.id) return;
                  showChat(null);
                  setListOpen(true);
                }}
              />
            </Suspense>
          </div>
        ) : (
          hasChat && (
            <TutorChat
              key={chat.key}
              chatId={chat.id}
              courseId={chat.courseId}
              onChatChange={handleChatChange}
              onOpenChat={showChat}
              // On phones the chat covers the page that a source opens.
              onNavigate={isWide ? undefined : onClose}
            />
          )
        )}
      </div>
    </>
  );
}

function Subject({ courseId }: { courseId: string | null }) {
  const titles = useCourseTitles();
  return (
    <p className="truncate text-[13px]/[18px] text-fg-muted">
      {courseId ? (titles.get(courseId) ?? "Another course") : "All my courses"}
    </p>
  );
}

/** A hint for a quiz question, or feedback on a finished assessment. */
function Notice() {
  const notice = useAITutorStore((state) => state.notice);
  const close = useAITutorStore((state) => state.closeNotice);
  if (!notice) return null;

  return (
    <section
      role="status"
      className="m-3 mb-0 flex max-h-[45%] flex-none items-start gap-1 overflow-y-auto rounded-box bg-primary-soft py-2 pl-3.5"
    >
      <div className="min-w-0 grow py-1.5">
        <h3 className="mb-1 font-medium">{notice.title}</h3>
        <TutorMarkdown text={notice.text} />
      </div>
      <IconButton
        aria-label={`Close: ${notice.title}`}
        onClick={close}
        sx={{ position: "sticky", top: 0 }}
      >
        <Close fontSize="small" />
      </IconButton>
    </section>
  );
}
