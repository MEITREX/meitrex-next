import { Link } from "@/src/navigation";
import { itemCategories } from "./itemCategories";

/** Links to the categories of the shop or the inventory. */
export function CategoryNavigation({
  base,
  active,
}: {
  base: string;
  active: string;
}) {
  return (
    <nav aria-label="Categories" className="flex flex-wrap gap-2">
      {itemCategories.map(({ path, label }) => (
        <Link
          key={path}
          href={`${base}/${path}`}
          aria-current={path === active ? "page" : undefined}
          className={`flex min-h-9 items-center rounded-full border px-3.5 text-sm font-medium max-wide:min-h-tap ${
            path === active
              ? "border-primary bg-primary-soft text-nav-active"
              : "border-line-strong text-fg-muted hover:bg-surface-hover"
          }`}
        >
          {label}
        </Link>
      ))}
    </nav>
  );
}
