import { getOidcRedirectUrl } from "@/src/config";
import { type Farewell, setFarewell } from "@/src/farewell";
import { announceSignOut, clearTabStorage } from "@/src/session";
import { useAITutorStore } from "@/stores/aiTutorStore";
import { useAuth } from "react-oidc-context";

export function useSignOut() {
  const userId = useAuth().user?.profile.sub;
  const endSession = useEndSession();
  // Buttons call it with their event.
  return () => {
    // The answers of quizzes; which view was chosen may stay.
    forget((key) => key.startsWith(`meitrex-quiz:${userId}:`));
    endSession();
  };
}

/** Signs out a user whose data was deleted, and says so afterwards. */
export function useSignOutDeletedUser() {
  const userId = useAuth().user?.profile.sub;
  const endSession = useEndSession();
  return (farewell: Farewell) => {
    // Answers of quizzes, for example. Others may use this browser too.
    forget((key) => Boolean(userId && key.includes(userId)));
    endSession(farewell);
  };
}

function forget(isPersonal: (key: string) => boolean) {
  Object.keys(localStorage)
    .filter(isPersonal)
    .forEach((key) => localStorage.removeItem(key));
}

function useEndSession() {
  const auth = useAuth();
  const clearChat = useAITutorStore((state) => state.clearChat);

  return (farewell?: Farewell) => {
    clearTabStorage();
    if (farewell) setFarewell(farewell);
    clearChat();
    announceSignOut(auth.user?.session_state);
    void auth.signoutRedirect({
      post_logout_redirect_uri: getOidcRedirectUrl(),
    });
  };
}
