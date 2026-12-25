import { CategoryNavigation } from "@/components/items/CategoryNavigation";
import { InventoryView } from "@/components/items/InventoryView";
import { itemCategories } from "@/components/items/itemCategories";
import { LoadingState } from "@/components/ui/LoadingState";
import { notFound, useParams } from "@/src/navigation";
import { Suspense } from "react";

export default function InventoryCategoryPage() {
  const params = useParams<{ category: string }>();
  const category = itemCategories.find(({ path }) => path === params.category);
  if (!category) notFound();

  return (
    <>
      <CategoryNavigation base="/items/inventory" active={category.path} />
      <Suspense fallback={<LoadingState />}>
        <InventoryView type={category.type} />
      </Suspense>
    </>
  );
}
