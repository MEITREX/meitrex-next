import { ConfirmationDialog } from "@/components/dialogs/ConfirmationDialog";
import {
  createContext,
  ReactNode,
  useCallback,
  useContext,
  useRef,
  useState,
} from "react";

// Define the shape of the options our confirm function will take.
interface ConfirmOptions {
  title: string;
  message: string;
  /** Names the action, for example "Delete"; "Confirm" if left out. */
  confirmText?: string;
  /** "error" for actions that delete something */
  severity?: "error" | "info";
}

// 1. Create the Context
// This creates a "channel" for other components to communicate with our provider.
const ConfirmationContext = createContext((_options: ConfirmOptions) =>
  Promise.resolve(false),
);

// 2. Create the Provider
// This component will wrap our app. It holds the state and logic.
export function ConfirmationProvider({ children }: { children: ReactNode }) {
  const [options, setOptions] = useState<ConfirmOptions | null>(null);

  // This will hold the `resolve` function of the promise we create.
  const [resolve, setResolve] = useState<(value: boolean) => void>(() => {});

  // This is the function that components will call.
  const confirm = useCallback((options: ConfirmOptions) => {
    // We return a promise that will resolve when the user clicks a button.
    return new Promise<boolean>((resolve) => {
      setOptions(options); // Set the title and message
      setResolve(() => resolve); // Store the promise's resolve function
    });
  }, []);

  // The promise is resolved after the dialog has disappeared. Otherwise it
  // would give the focus back to something that the caller has just closed.
  const answer = useRef(false);
  const handleClose = (isConfirmed: boolean) => {
    answer.current = isConfirmed;
    setOptions(null);
  };

  return (
    <ConfirmationContext.Provider value={confirm}>
      {children}
      {/* The actual dialog component is rendered here */}
      <ConfirmationDialog
        open={options !== null}
        title={options?.title ?? ""}
        message={options?.message ?? ""}
        confirmText={options?.confirmText}
        severity={options?.severity}
        onConfirm={() => handleClose(true)}
        onCancel={() => handleClose(false)}
        onExited={() => resolve(answer.current)}
      />
    </ConfirmationContext.Provider>
  );
}

export function useConfirmation() {
  return useContext(ConfirmationContext);
}
