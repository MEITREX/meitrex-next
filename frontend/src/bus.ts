import { useEffect, useEffectEvent } from "react";

/** Events exchanged between components that do not share a parent. */
export type BusEvent =
  | { type: "searchSimilarEntity"; segmentId: string }
  | { type: "notificationAdded" }
  /** The server refuses the user, because the account was deleted. */
  | { type: "accountDeleted" };

type Listener = (event: BusEvent) => void;

const listeners = new Set<Listener>();

export function dispatch(event: BusEvent) {
  [...listeners].forEach((listener) => listener(event));
}

/** Calls `handler` for every dispatched event of the given type. */
export default function useBus<T extends BusEvent["type"]>(
  type: T,
  handler: (event: Extract<BusEvent, { type: T }>) => void,
) {
  const onEvent = useEffectEvent((event: BusEvent) => {
    if (event.type === type) {
      handler(event as Extract<BusEvent, { type: T }>);
    }
  });

  useEffect(() => {
    const listener: Listener = (event) => onEvent(event);
    listeners.add(listener);
    return () => {
      listeners.delete(listener);
    };
  }, []);
}
