import { useState } from "react";

const withoutSignature = (url: string) => url.split("?", 1)[0];

/**
 * Keeps the first address of a file as long as only its signature changes, so
 * that new data from the server does not load a video or document again.
 */
export function useStableUrl(url: string) {
  const [stable, setStable] = useState(url);
  const isSame = withoutSignature(stable) === withoutSignature(url);
  if (!isSame) setStable(url);
  return [isSame ? stable : url, () => setStable(url)] as const;
}
