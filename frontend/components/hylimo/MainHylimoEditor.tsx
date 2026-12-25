import { LoadingState } from "@/components/ui/LoadingState";
import { type ComponentProps, lazy, Suspense } from "react";

const HylimoEditor = lazy(() => import("./HylimoEditor"));

/** Editor for the code of a diagram, with the diagram beside it. */
export default function MainHylimoEditor(
  props: ComponentProps<typeof HylimoEditor>,
) {
  return (
    <Suspense fallback={<LoadingState label="Loading editor" />}>
      <HylimoEditor {...props} />
    </Suspense>
  );
}
