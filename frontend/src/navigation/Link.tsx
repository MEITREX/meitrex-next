import type { ComponentProps } from "react";
import { Link as RouterLink, useLocation } from "react-router";
import { toAppPath } from "./address";

export type LinkProps = Omit<ComponentProps<"a">, "href"> & {
  href: string;
  /** Replaces the current entry of the browser's history. */
  replace?: boolean;
};

/** A link to a page of the app, or to another site. */
export function Link({ href, replace, ...props }: LinkProps) {
  const { pathname, search } = useLocation();
  const path = toAppPath(href, window.location.origin + pathname + search);

  return path === undefined ? (
    <a {...props} href={href} />
  ) : (
    <RouterLink {...props} to={path} replace={replace} />
  );
}
