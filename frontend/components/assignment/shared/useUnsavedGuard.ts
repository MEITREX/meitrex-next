import { useConfirmation } from "@/src/useConfirmation";
import { useRouter } from "@/src/navigation";
import { useEffect } from "react";

/**
 * Asks before a link or the browser leaves a page with unsaved changes. Links
 * are caught on the document, because the router offers no way to stop a
 * navigation. The "back" of the browser cannot be stopped at all.
 */
export function useUnsavedGuard(hasChanges: boolean, message: string) {
  const router = useRouter();
  const confirm = useConfirmation();

  useEffect(() => {
    if (!hasChanges) return;

    const onBeforeUnload = (event: BeforeUnloadEvent) => event.preventDefault();

    const onClick = async (event: MouseEvent) => {
      const link =
        event.target instanceof Element ? event.target.closest("a") : null;
      if (
        !link?.href ||
        link.target === "_blank" ||
        link.hasAttribute("download") ||
        event.button !== 0 ||
        event.ctrlKey ||
        event.metaKey ||
        event.shiftKey ||
        event.altKey
      ) {
        return;
      }
      const url = new URL(link.href);
      // other sites are covered by "beforeunload"
      if (
        url.origin !== location.origin ||
        url.pathname === location.pathname
      ) {
        return;
      }
      event.preventDefault();
      event.stopPropagation();
      if (
        await confirm({
          title: "Leave without saving?",
          message,
          confirmText: "Leave",
        })
      ) {
        router.push(url.pathname + url.search + url.hash);
      }
    };

    window.addEventListener("beforeunload", onBeforeUnload);
    document.addEventListener("click", onClick, true);
    return () => {
      window.removeEventListener("beforeunload", onBeforeUnload);
      document.removeEventListener("click", onClick, true);
    };
  }, [hasChanges, message, confirm, router]);
}
