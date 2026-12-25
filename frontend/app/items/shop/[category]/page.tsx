import { CategoryNavigation } from "@/components/items/CategoryNavigation";
import { ShopView } from "@/components/items/ShopView";
import { itemCategories } from "@/components/items/itemCategories";
import { LoadingState } from "@/components/ui/LoadingState";
import { notFound, useParams } from "@/src/navigation";
import { Suspense } from "react";

export default function ShopCategoryPage() {
  const params = useParams<{ category: string }>();
  const category = itemCategories.find(({ path }) => path === params.category);
  if (!category) notFound();

  return (
    <>
      <CategoryNavigation base="/items/shop" active={category.path} />
      <Suspense fallback={<LoadingState />}>
        <ShopView type={category.type} />
      </Suspense>
    </>
  );
}
