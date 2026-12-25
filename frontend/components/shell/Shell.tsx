import { PageLoading } from "@/components/PageLoading";
import { useSheetScroll } from "@/src/navigation";
import { useIsWide } from "@/src/useIsWide";
import { type ReactNode, Suspense } from "react";
import { BottomNav } from "./BottomNav";
import { Notifications } from "./Notifications";
import { PhoneHeader, PhoneHeaderProvider } from "./PhoneHeader";
import { Sidebar } from "./Sidebar";

/**
 * Frame around every page: sidebar and rounded sheet on wide screens; title
 * bar, sheet and bottom navigation below 900px.
 */
export function Shell({ children }: { children: ReactNode }) {
  const isWide = useIsWide();
  const sheetRef = useSheetScroll();

  return (
    <PhoneHeaderProvider>
      <div className="flex h-full overflow-hidden bg-canvas max-wide:flex-col">
        {isWide ? (
          <Sidebar key="sidebar" />
        ) : (
          <PhoneHeader
            key="header"
            actions={
              <Suspense fallback={null}>
                <Notifications />
              </Suspense>
            }
          />
        )}
        <div
          key="content"
          ref={sheetRef}
          className="flex min-h-0 min-w-0 grow flex-col overflow-y-auto wide:py-6 wide:pr-6"
        >
          <div className="min-w-0 grow rounded-sheet bg-surface px-(--mx-sheet-x) pt-(--mx-sheet-y) pb-6 max-wide:rounded-b-none wide:pb-24">
            <Suspense fallback={<PageLoading />}>{children}</Suspense>
          </div>
        </div>
        {!isWide && <BottomNav key="bottom" />}
      </div>
    </PhoneHeaderProvider>
  );
}
