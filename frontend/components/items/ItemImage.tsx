import type { CatalogueItem } from "./types/Types";

/** Square picture of an item, as wide as the element around it. */
export function ItemImage({
  item,
}: {
  item: Pick<CatalogueItem, "url" | "foreColor" | "backColor">;
}) {
  return (
    <span
      className="relative flex aspect-square w-full items-center justify-center overflow-hidden rounded-box border border-line-strong bg-surface"
      style={item.backColor ? { backgroundColor: item.backColor } : undefined}
    >
      {item.url && (
        <img
          src={item.url}
          alt=""
          width={500}
          height={500}
          loading="lazy"
          decoding="async"
          className="absolute inset-0 size-full object-cover"
        />
      )}
      {/* a background with the colour of the box that lies on it */}
      {item.foreColor && (
        <span
          className="relative size-[70%] rounded-box"
          style={{ backgroundColor: item.foreColor }}
        />
      )}
    </span>
  );
}
