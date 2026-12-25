import { useEffect, useState } from "react";

/** Copies text and says for two seconds which one was copied. */
export function useCopy() {
  const [copied, setCopied] = useState<string | null>(null);

  useEffect(() => {
    if (!copied) return;
    const timer = setTimeout(() => setCopied(null), 2_000);
    return () => clearTimeout(timer);
  }, [copied]);

  return {
    /** The `name` given to the last copy. */
    copied,
    copy: async (name: string, text: string) => {
      try {
        await navigator.clipboard.writeText(text);
        setCopied(name);
      } catch {
        // Browsers refuse this without https; the text can still be selected.
        setCopied(null);
      }
    },
  };
}
