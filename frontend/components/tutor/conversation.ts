import type { RequestError } from "@/src/request";
import type { Turn, TurnEvent } from "./tutorApi";

/** Everything the chat window knows about the open chat. */
export type Conversation = {
  /** Null until the first question has been sent. */
  chatId: string | null;
  courseId: string | null;
  turns: readonly Turn[];
  isLoading: boolean;
  loadError: RequestError | null;
  /** A question on its way to the server. */
  pending: string | null;
  /** The turn whose events we receive; also after the answer, for verdicts. */
  followed: string | null;
  /** The answer so far of the followed turn, and the number of its last event. */
  text: string;
  seq: number;
  /** How often we have tried to find the running turn again. */
  lost: number;
  /** A new question ended the wait for the verdicts of the previous answer. */
  missesVerdicts: boolean;
};

export type Action =
  | { type: "loading" }
  | {
      type: "loaded";
      chat: { id: string; courseId: string | null; turns: readonly Turn[] };
    }
  | { type: "loadFailed"; error: RequestError }
  | { type: "gone" }
  | { type: "asking"; question: string }
  | { type: "askFailed" }
  | { type: "started"; turn: Turn }
  | { type: "changed"; turn: Turn }
  | { type: "event"; turnId: string; event: TurnEvent }
  | { type: "streamEnded"; turnId: string };

export function newConversation(
  chatId: string | null,
  courseId: string | null,
): Conversation {
  return {
    chatId,
    courseId,
    turns: [],
    isLoading: chatId !== null,
    loadError: null,
    pending: null,
    followed: null,
    text: "",
    seq: -1,
    lost: 0,
    missesVerdicts: false,
  };
}

export function reduce(state: Conversation, action: Action): Conversation {
  switch (action.type) {
    case "loading":
      return { ...state, isLoading: true, loadError: null };

    case "loaded": {
      const { chat } = action;
      // What the subscription has told us is newer than the database.
      const own = state.turns.find(({ id }) => id === state.followed);
      const turns = chat.turns.map((turn) =>
        turn.id === own?.id ? own : turn,
      );
      const running = turns.findLast(({ status }) => status === "RUNNING");
      const loaded: Conversation = {
        ...state,
        chatId: chat.id,
        courseId: chat.courseId,
        turns: own && !turns.includes(own) ? [...turns, own] : turns,
        isLoading: false,
        loadError: null,
        lost: 0,
        missesVerdicts: false,
      };
      return running && running.id !== state.followed
        ? follow(loaded, running.id)
        : loaded;
    }

    case "loadFailed":
      return {
        ...state,
        isLoading: false,
        // With something to read, the next attempt can wait silently.
        loadError: state.turns.length === 0 ? action.error : null,
        lost: state.lost > 0 ? state.lost + 1 : 0,
        missesVerdicts: false,
      };

    case "gone":
      return newConversation(null, state.courseId);

    case "asking":
      return { ...state, pending: action.question };

    case "askFailed":
      return { ...state, pending: null };

    case "started":
      return follow(
        {
          ...withTurn(state, action.turn),
          chatId: action.turn.chatId,
          pending: null,
          missesVerdicts: state.missesVerdicts || state.followed !== null,
        },
        action.turn.id,
      );

    case "changed":
      return withTurn(state, action.turn);

    case "event":
      return action.turnId === state.followed
        ? applyEvent(state, action.turnId, action.event)
        : state;

    case "streamEnded": {
      if (action.turnId !== state.followed) return state;
      const turn = state.turns.find(({ id }) => id === action.turnId);
      return {
        ...state,
        followed: null,
        lost: turn?.status === "RUNNING" ? 1 : 0,
      };
    }
  }
}

function follow(state: Conversation, turnId: string): Conversation {
  return { ...state, followed: turnId, text: "", seq: -1 };
}

function withTurn(state: Conversation, turn: Turn): Conversation {
  const isKnown = state.turns.some(({ id }) => id === turn.id);
  return {
    ...state,
    turns: isKnown
      ? state.turns.map((old) => (old.id === turn.id ? turn : old))
      : [...state.turns, turn],
  };
}

function applyEvent(
  state: Conversation,
  turnId: string,
  event: TurnEvent,
): Conversation {
  if (event.__typename === "%other") return state;
  // The connection sends a snapshot again after every interruption.
  if (event.__typename === "TutorTurnSnapshot") {
    return {
      ...withTurn(state, event.turn),
      text: event.text,
      seq: event.seq,
    };
  }
  if (event.seq <= state.seq) return state;

  const next = { ...state, seq: event.seq };
  const turn = state.turns.find(({ id }) => id === turnId);
  switch (event.__typename) {
    case "TutorTextDelta":
      return { ...next, text: state.text + event.text };
    case "TutorTextReset":
      return { ...next, text: "" };
    case "TutorTurnFinished":
      return { ...withTurn(next, event.turn), text: "" };
    case "TutorCitationsChecked":
      return turn
        ? withTurn(next, { ...turn, citations: event.citations })
        : next;
    case "TutorStepChanged": {
      if (!turn) return next;
      const { step } = event;
      const steps = turn.steps.some(({ id }) => id === step.id)
        ? turn.steps.map((old) => (old.id === step.id ? step : old))
        : [...turn.steps, step];
      return withTurn(next, { ...turn, steps });
    }
  }
}
