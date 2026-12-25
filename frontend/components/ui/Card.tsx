import type { ComponentPropsWithoutRef, ElementType } from "react";

type CardProps<T extends ElementType> = {
  /** Element or component to render, for example `Link` or "li". */
  as?: T;
  /** Grey box without outline, for the one thing that should stand out. */
  muted?: boolean;
  className?: string;
} & Omit<ComponentPropsWithoutRef<T>, "as" | "className">;

/** Outlined box for one item or one section of a page. */
export function Card<T extends ElementType = "div">({
  as,
  muted = false,
  className,
  ...props
}: CardProps<T>) {
  const Component: ElementType = as ?? "div";
  const isInteractive = "href" in props || "onClick" in props;
  return (
    <Component
      className={`block min-w-0 rounded-card p-4 text-left sm:p-5 ${
        muted ? "bg-surface-muted" : "border border-line-strong bg-surface"
      } ${isInteractive ? "hover:bg-surface-hover" : ""} ${className ?? ""}`}
      {...props}
    />
  );
}
