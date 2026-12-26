import { create } from "zustand";
import { createJSONStorage, persist } from "zustand/middleware";

/** A text the tutor shows without having been asked. */
export type TutorNotice = { title: string; text: string };

export type OpenChat = { id: string; courseId: string | null };

interface TutorState {
  showChat: boolean;
  notice: TutorNotice | null;
  /** What the user has typed but not sent. */
  draft: string;
  /**
   * The chat that was open last, for each course (and "" outside of courses).
   * It is opened again after a reload, and a running answer goes on there.
   */
  lastChats: Record<string, OpenChat>;
  openChat: () => void;
  closeChat: () => void;
  /** Forgets everything, for signing out. */
  clearChat: () => void;
  rememberChat: (courseId: string | undefined, chat: OpenChat | null) => void;
  setDraft: (draft: string) => void;
  closeNotice: () => void;
  /** On a phone the chat would cover the page: there it waits to be opened. */
  showProactiveFeedback: (feedback: string, open: boolean) => void;
}

export const useAITutorStore = create<TutorState>()(
  persist(
    (set) => ({
      showChat: false,
      notice: null,
      draft: "",
      lastChats: {},
      openChat: () => set({ showChat: true }),
      closeChat: () => set({ showChat: false, notice: null }),
      clearChat: () =>
        set({ showChat: false, notice: null, draft: "", lastChats: {} }),
      rememberChat: (courseId, chat) =>
        set(({ lastChats }) => {
          const { [courseId ?? ""]: _old, ...others } = lastChats;
          return {
            lastChats: chat ? { ...others, [courseId ?? ""]: chat } : others,
          };
        }),
      setDraft: (draft) => set({ draft }),
      closeNotice: () => set({ notice: null }),
      showProactiveFeedback: (text, open) =>
        set(({ showChat }) => ({
          showChat: showChat || open,
          notice: { title: "Your result", text },
        })),
    }),
    {
      name: "tutor-storage",
      storage: createJSONStorage(() => localStorage),
      partialize: ({ lastChats }) => ({ lastChats }),
      // Version 0 held the messages of the old tutor.
      version: 1,
      migrate: () => ({ lastChats: {} }),
    },
  ),
);
