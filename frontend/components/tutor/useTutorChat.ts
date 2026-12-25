import type { tutorApiChatQuery } from "@/__generated__/tutorApiChatQuery.graphql";
import type { tutorApiRunningTurnsQuery } from "@/__generated__/tutorApiRunningTurnsQuery.graphql";
import type { tutorApiStartTurnMutation } from "@/__generated__/tutorApiStartTurnMutation.graphql";
import type { tutorApiStopTurnMutation } from "@/__generated__/tutorApiStopTurnMutation.graphql";
import type { tutorApiTurnSubscription } from "@/__generated__/tutorApiTurnSubscription.graphql";
import {
  execute,
  executeOnce,
  type RequestError,
  toRequestError,
} from "@/src/request";
import { onReconnect } from "@/src/RelayEnvironment";
import type { OpenChat } from "@/stores/aiTutorStore";
import { useCallback, useEffect, useReducer, useState } from "react";
import { useRelayEnvironment } from "react-relay";
import { newConversation, reduce } from "./conversation";
import {
  chatQuery,
  runningTurnsQuery,
  startTurnMutation,
  stopTurnMutation,
  turnSubscription,
} from "./tutorApi";

export type AskProblem = {
  error: RequestError;
  /** Another chat in which the tutor is still answering. */
  busyChat?: OpenChat & { title: string | null };
};

/**
 * One chat with the tutor. It follows a running answer, wherever that was
 * started, and finds it again after the connection was lost.
 */
export function useTutorChat({
  chatId: initialChatId,
  courseId: initialCourseId,
  onChatChange,
}: {
  chatId: string | null;
  courseId: string | null;
  /** The chat got its id with the first question, or it no longer exists. */
  onChatChange: (chat: OpenChat | null) => void;
}) {
  const environment = useRelayEnvironment();
  const [state, dispatch] = useReducer(reduce, null, () =>
    newConversation(initialChatId, initialCourseId),
  );
  const [problem, setProblem] = useState<AskProblem | null>(null);
  const { chatId, courseId, followed, lost, missesVerdicts } = state;

  const load = useCallback(async () => {
    if (!chatId) return;
    try {
      const { tutorChat } = await executeOnce<tutorApiChatQuery>(
        environment,
        chatQuery,
        { id: chatId },
      );
      if (tutorChat) {
        dispatch({
          type: "loaded",
          chat: { ...tutorChat, courseId: tutorChat.courseId ?? null },
        });
        return tutorChat;
      }
      dispatch({ type: "gone" });
      onChatChange(null);
    } catch (error) {
      dispatch({ type: "loadFailed", error: toRequestError(error) });
    }
  }, [environment, chatId, onChatChange]);

  const { isLoading } = state;
  useEffect(() => {
    if (isLoading) void load();
  }, [isLoading, load]);

  useEffect(() => {
    if (!followed) return;
    const end = () => dispatch({ type: "streamEnded", turnId: followed });
    const subscription = execute<tutorApiTurnSubscription>(
      environment,
      turnSubscription,
      { turnId: followed },
    ).subscribe({
      next: ({ tutorTurn }) =>
        dispatch({ type: "event", turnId: followed, event: tutorTurn }),
      error: end,
      complete: end,
    });
    return () => subscription.unsubscribe();
  }, [environment, followed]);

  // The stream ended before the answer did: look for the turn again.
  useEffect(() => {
    if (lost === 0) return;
    const timer = setTimeout(load, Math.min(2 ** lost, 30) * 1000);
    return () => clearTimeout(timer);
  }, [lost, load]);

  useEffect(() => {
    if (missesVerdicts && !followed && lost === 0) void load();
  }, [missesVerdicts, followed, lost, load]);

  // The chat may have gone on in another tab. A followed turn needs nothing:
  // its subscription starts again by itself, with everything so far.
  useEffect(() => {
    if (followed) return;
    const onVisible = () => {
      if (document.visibilityState === "visible") void load();
    };
    document.addEventListener("visibilitychange", onVisible);
    const stopListening = onReconnect(() => void load());
    return () => {
      document.removeEventListener("visibilitychange", onVisible);
      stopListening();
    };
  }, [followed, load]);

  async function findBusyChat() {
    const own = await load();
    if (own?.turns.some(({ status }) => status === "RUNNING")) return;
    const { tutorChats } = await executeOnce<tutorApiRunningTurnsQuery>(
      environment,
      runningTurnsQuery,
      {},
    );
    const busy = tutorChats.find(({ turns }) =>
      turns.some(({ status }) => status === "RUNNING"),
    );
    return (
      busy && {
        id: busy.id,
        courseId: busy.courseId ?? null,
        title: busy.title ?? null,
      }
    );
  }

  /** Returns whether the question has been sent. */
  async function ask(question: string): Promise<boolean> {
    setProblem(null);
    dispatch({ type: "asking", question });
    try {
      const { startTutorTurn: turn } =
        await executeOnce<tutorApiStartTurnMutation>(
          environment,
          startTurnMutation,
          { input: { chatId, courseId, question } },
        );
      dispatch({ type: "started", turn });
      if (!chatId) onChatChange({ id: turn.chatId, courseId });
      return true;
    } catch (caught) {
      const error = toRequestError(caught);
      dispatch({ type: "askFailed" });
      setProblem({ error });
      if (error.code === "TURN_RUNNING") {
        const busyChat = await findBusyChat().catch(() => undefined);
        setProblem({ error, busyChat });
      }
      return false;
    }
  }

  const [isStopping, setStopping] = useState(false);

  async function stop() {
    const running = state.turns.findLast(({ status }) => status === "RUNNING");
    if (!running) return;
    setStopping(true);
    try {
      const { stopTutorTurn: turn } =
        await executeOnce<tutorApiStopTurnMutation>(
          environment,
          stopTurnMutation,
          { turnId: running.id },
        );
      dispatch({ type: "changed", turn });
    } catch (error) {
      setProblem({ error: toRequestError(error) });
    }
    setStopping(false);
  }

  return {
    ...state,
    problem,
    closeProblem: () => setProblem(null),
    reload: () => dispatch({ type: "loading" }),
    ask,
    stop,
    isStopping,
    isAnswering:
      state.pending !== null ||
      state.turns.some(({ status }) => status === "RUNNING"),
  };
}
