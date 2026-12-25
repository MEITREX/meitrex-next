import {
  createContext,
  type ReactNode,
  useContext,
  useMemo,
  useState,
} from "react";

type Currency = {
  /** The user's coins; null until they are loaded or while items are off. */
  points: number | null;
  setPoints: (points: number) => void;
};

const CurrencyContext = createContext<Currency | undefined>(undefined);

export function CurrencyProvider({ children }: { children: ReactNode }) {
  const [points, setPoints] = useState<number | null>(null);
  const value = useMemo(() => ({ points, setPoints }), [points]);
  return <CurrencyContext value={value}>{children}</CurrencyContext>;
}

export function useCurrency() {
  const currency = useContext(CurrencyContext);
  if (!currency) {
    throw new Error("useCurrency must be used within CurrencyProvider");
  }
  return currency;
}
