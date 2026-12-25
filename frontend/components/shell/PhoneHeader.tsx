import {
  createContext,
  type ReactNode,
  useCallback,
  useContext,
  useId,
  useLayoutEffect,
  useMemo,
  useState,
} from "react";
import { createPortal } from "react-dom";
import { Brand } from "./Brand";

type Claim = { id: string; layout: boolean };

type PhoneHeaderState = {
  slot: HTMLElement | null;
  setSlot: (element: HTMLElement | null) => void;
  activeId: string | undefined;
  claim: (claim: Claim) => () => void;
};

const PhoneHeaderContext = createContext<PhoneHeaderState | null>(null);

export function PhoneHeaderProvider({ children }: { children: ReactNode }) {
  const [slot, setSlot] = useState<HTMLElement | null>(null);
  const [claims, setClaims] = useState<Claim[]>([]);

  const claim = useCallback((newClaim: Claim) => {
    setClaims((old) => [...old, newClaim]);
    return () => setClaims((old) => old.filter(({ id }) => id !== newClaim.id));
  }, []);

  // The header of a page wins over the one of its layout.
  const activeId = (
    claims.findLast(({ layout }) => !layout) ?? claims.findLast(() => true)
  )?.id;

  const value = useMemo(
    () => ({ slot, setSlot, activeId, claim }),
    [slot, activeId, claim],
  );

  return <PhoneHeaderContext value={value}>{children}</PhoneHeaderContext>;
}

function usePhoneHeader() {
  const state = useContext(PhoneHeaderContext);
  if (!state) throw new Error("The shell is missing around this component");
  return state;
}

/** Bar above the sheet on phones; PageHeader fills it. */
export function PhoneHeader({ actions }: { actions?: ReactNode }) {
  const { setSlot, activeId } = usePhoneHeader();

  return (
    <header className="flex min-h-16 flex-none items-center gap-1 px-2 pt-[calc(env(safe-area-inset-top)+0.5rem)] pb-2">
      <div
        ref={setSlot}
        className={activeId ? "flex min-w-0 grow items-center gap-1" : "hidden"}
      />
      {!activeId && (
        <div className="grow px-2">
          <Brand size="small" />
        </div>
      )}
      {actions}
    </header>
  );
}

/**
 * Lets a page header show its title in the bar at the top on phones. Returns
 * whether this header is the one in charge and a function to render into it.
 */
export function usePhoneHeaderSlot({
  enabled,
  layout,
}: {
  enabled: boolean;
  layout: boolean;
}) {
  const id = useId();
  const { slot, activeId, claim } = usePhoneHeader();

  useLayoutEffect(() => {
    if (enabled) return claim({ id, layout });
  }, [enabled, layout, id, claim]);

  const isActive = enabled && activeId === id;
  return {
    isActive,
    renderInHeader: (content: ReactNode) =>
      isActive && slot ? createPortal(content, slot) : null,
  };
}
