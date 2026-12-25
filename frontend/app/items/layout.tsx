import { useCurrency } from "@/app/contexts/CurrencyContext";
import { FeatureRoute } from "@/components/gamification-guard/FeatureRoute";
import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { Coins } from "@/components/items/Coins";
import { LoadingState } from "@/components/ui/LoadingState";
import { NavTabs } from "@/components/ui/NavTabs";
import { PageHeader } from "@/components/ui/PageHeader";
import { type ReactNode, Suspense } from "react";

export default function ItemsLayout({ children }: { children: ReactNode }) {
  const { items, lottery } = useFeatures();
  const { points } = useCurrency();

  return (
    <main>
      <PageHeader
        inLayout
        title="Items"
        subtitle={
          items &&
          points !== null && (
            <>
              You have <Coins amount={points} withWord />
            </>
          )
        }
      />
      <FeatureRoute feature="items">
        <NavTabs
          label="Items"
          tabs={[
            { label: "Inventory", href: "/items/inventory" },
            { label: "Shop", href: "/items/shop" },
            ...(lottery ? [{ label: "Lottery", href: "/items/lottery" }] : []),
          ]}
        />
        <div className="pt-4">
          <Suspense fallback={<LoadingState />}>{children}</Suspense>
        </div>
      </FeatureRoute>
    </main>
  );
}
