import { useSettingsAccess } from "@/components/admin-settings/useSettingsAccess";
import { AdminPanelSettingsOutlined } from "@mui/icons-material";
import { Link, usePathname } from "@/src/navigation";
import type { ReactNode } from "react";

/** White box in the sidebar that groups navigation items. */
export function NavBox({
  title,
  children,
}: {
  title?: string;
  children: ReactNode;
}) {
  return (
    <div className="flex flex-col gap-1 rounded-box bg-surface p-2.5">
      {title && (
        <h2 className="px-3 pt-1 pb-0.5 text-sm text-fg-muted">{title}</h2>
      )}
      {children}
    </div>
  );
}

const itemClasses =
  "flex min-h-tap w-full items-center gap-3.5 rounded-control px-3 py-2 text-left [&_svg]:flex-none";

export function NavItem({
  href,
  icon,
  children,
  exact = false,
  onClick,
}: {
  href: string;
  icon: ReactNode;
  children: ReactNode;
  exact?: boolean;
  onClick?: () => void;
}) {
  const isActive = useIsActive(href, exact);
  return (
    <Link
      href={href}
      onClick={onClick}
      aria-current={isActive ? "page" : undefined}
      className={`${itemClasses} ${
        isActive
          ? "bg-nav-active-bg font-medium text-nav-active"
          : "text-fg hover:bg-surface-hover [&_svg]:text-fg-muted"
      }`}
    >
      {icon}
      <span className="line-clamp-2 min-w-0 wrap-anywhere">{children}</span>
    </Link>
  );
}

/** Link to settings and users of the installation, for those who may change them. */
export function AdminNavItem({ onClick }: { onClick?: () => void }) {
  const { isSuperUser } = useSettingsAccess();
  if (!isSuperUser) return null;
  return (
    <NavItem
      href="/admin"
      icon={<AdminPanelSettingsOutlined />}
      onClick={onClick}
    >
      Administration
    </NavItem>
  );
}

export function NavButton({
  icon,
  children,
  onClick,
  expanded,
}: {
  icon: ReactNode;
  children: ReactNode;
  onClick: () => void;
  expanded?: boolean;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      aria-expanded={expanded}
      className={`${itemClasses} bg-transparent text-fg hover:bg-surface-hover [&_svg]:text-fg-muted`}
    >
      {icon}
      <span className="min-w-0">{children}</span>
    </button>
  );
}

export function useIsActive(href: string, exact: boolean) {
  const pathname = usePathname();
  return pathname === href || (!exact && pathname.startsWith(`${href}/`));
}
