import { useCourseRights } from "@/components/courses/shared/useCourseRights";
import { usePublicSettings } from "@/src/publicSettings";
import { useIsWide } from "@/src/useIsWide";
import { isUUID } from "@/src/utils";
import { useAITutorStore } from "@/stores/aiTutorStore";
import { Dialog } from "@mui/material";
import { useParams } from "@/src/navigation";
import { useDeferredValue, useRef } from "react";
import { ErrorBoundary } from "react-error-boundary";
import TutorAvatar from "./TutorAvatar";
import { TutorPanel } from "./TutorPanel";
import { useVisibleArea } from "./useVisibleArea";

/**
 * The tutor: a button with a chat window on wide screens, a full screen chat on
 * phones, where the bottom navigation opens it. Nothing of it is shown where
 * the tutor is switched off, except hints and feedback.
 */
export default function TutorWidget() {
  const { courseId } = useParams<{ courseId?: string }>();
  // Somebody who is about to join a course can't load its settings yet.
  const { canOpen } = useCourseRights(courseId ?? "");
  return (
    <ErrorBoundary fallback={null} resetKeys={[courseId]}>
      <Widget
        courseId={
          courseId && isUUID(courseId) && canOpen ? courseId : undefined
        }
      />
    </ErrorBoundary>
  );
}

function Widget(props: { courseId?: string }) {
  // The settings of the next course load while the chat stays on the screen.
  const courseId = useDeferredValue(props.courseId);
  const hasChat = usePublicSettings(courseId).isOn("ai.tutor.available");

  const isWide = useIsWide();
  const hasNotice = useAITutorStore((state) => state.notice !== null);
  const showChat = useAITutorStore((state) => state.showChat);
  const open = useAITutorStore((state) => state.openChat);
  const close = useAITutorStore((state) => state.closeChat);

  const isOpen = showChat && (hasChat || hasNotice);
  const button = useRef<HTMLButtonElement>(null);
  function handleClose() {
    close();
    // Otherwise the focus is lost with the field it was in.
    button.current?.focus();
  }
  const panel = (
    <TutorPanel courseId={courseId} hasChat={hasChat} onClose={handleClose} />
  );

  if (!isWide) {
    return (
      <PhoneDialog isOpen={isOpen} onClose={close}>
        {panel}
      </PhoneDialog>
    );
  }

  return (
    <>
      {isOpen && (
        <section
          aria-labelledby="tutor-title"
          onKeyDown={(event) => event.key === "Escape" && handleClose()}
          className={`fixed right-10 bottom-28 z-1200 flex w-108 flex-col overflow-hidden rounded-card border border-line-strong bg-surface shadow-popover ${
            hasChat
              ? "h-[min(680px,calc(100dvh-144px))]"
              : "max-h-[min(680px,calc(100dvh-144px))]"
          }`}
        >
          {panel}
        </section>
      )}
      {hasChat && (
        <button
          ref={button}
          type="button"
          aria-expanded={isOpen}
          onClick={isOpen ? close : open}
          className="fixed right-10 bottom-10 z-1200 flex min-h-14 items-center gap-2.5 rounded-full border border-line-strong bg-surface py-1 pr-5 pl-1.5 font-medium text-fg shadow-float hover:bg-surface-hover"
        >
          <TutorAvatar />
          Ask the tutor
        </button>
      )}
    </>
  );
}

function PhoneDialog({
  isOpen,
  onClose,
  children,
}: {
  isOpen: boolean;
  onClose: () => void;
  children: React.ReactNode;
}) {
  // Phones lay the keyboard over the page instead of making the page smaller.
  const visibleArea = useVisibleArea();
  return (
    <Dialog
      fullScreen
      open={isOpen}
      onClose={onClose}
      aria-labelledby="tutor-title"
      slotProps={{
        paper: {
          sx: {
            bgcolor: "var(--mx-canvas)",
            position: "absolute",
            left: 0,
            top: visibleArea?.top ?? 0,
            height: visibleArea?.height ?? "100%",
          },
        },
      }}
    >
      {children}
    </Dialog>
  );
}
