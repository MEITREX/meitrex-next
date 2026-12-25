import { Link, usePathname } from "@/src/navigation";
import { useEffect, useRef } from "react";

export type NavTab = { label: string; href: string };

/**
 * Tabs that are links to sub-pages. The row scrolls sideways when it is too
 * narrow. For tabs that only switch content on the page use MUI's Tabs.
 */
export function NavTabs({ label, tabs }: { label: string; tabs: NavTab[] }) {
  const pathname = usePathname();
  // Longest match, so that "/courses/1" is not active on "/courses/1/forum".
  const activeHref = tabs
    .map(({ href }) => href)
    .filter((href) => pathname === href || pathname.startsWith(`${href}/`))
    .sort((a, b) => b.length - a.length)[0];

  const navRef = useRef<HTMLElement>(null);
  const activeRef = useRef<HTMLAnchorElement>(null);
  useEffect(() => {
    const nav = navRef.current;
    const active = activeRef.current;
    if (!nav || !active) return;
    // Not scrollIntoView, which would move the page around it as well.
    nav.scrollLeft =
      active.offsetLeft - (nav.clientWidth - active.offsetWidth) / 2;
    // The place of the active tab also changes with the number of tabs.
  }, [activeHref, tabs.length]);

  return (
    <nav
      ref={navRef}
      aria-label={label}
      className="no-scrollbar relative flex overflow-x-auto border-b border-line-strong"
    >
      {tabs.map(({ label, href }) => {
        const isActive = href === activeHref;
        return (
          <Link
            key={href}
            ref={isActive ? activeRef : undefined}
            href={href}
            aria-current={
              pathname === href ? "page" : isActive ? "true" : undefined
            }
            className={`flex min-h-12 flex-none items-center border-b-3 px-4 pt-[3px] font-medium -outline-offset-3! ${
              isActive
                ? "border-primary text-primary"
                : "border-transparent text-fg-muted hover:bg-surface-hover"
            }`}
          >
            {label}
          </Link>
        );
      })}
    </nav>
  );
}
