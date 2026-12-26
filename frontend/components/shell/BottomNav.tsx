import GamificationGuard from "@/components/gamification-guard/GamificationGuard";
import { PageView, usePageView } from "@/src/currentView";
import { usePublicSettings } from "@/src/publicSettings";
import { useAITutorStore } from "@/stores/aiTutorStore";
import {
  BookOutlined,
  ChatOutlined,
  DashboardOutlined,
  Logout,
  PersonOutlined,
  Search,
  SettingsOutlined,
  StorefrontOutlined,
} from "@mui/icons-material";
import { Badge, Drawer } from "@mui/material";
import { Link } from "@/src/navigation";
import { type ReactNode, Suspense, useState } from "react";
import { LoadingState } from "@/components/ui/LoadingState";
import { LegalLinks } from "./LegalLinks";
import { AdminNavItem, NavButton, NavItem, useIsActive } from "./navigation";
import { SwitchViewButton } from "./Sidebar";
import { UserBox } from "./UserBox";
import { useShellData } from "./useShellData";
import { useSignOut } from "./useSignOut";

const itemClasses =
  "flex min-h-14 min-w-0 flex-1 basis-0 flex-col items-center justify-center gap-0.5 rounded-control bg-transparent text-xs";

/** Navigation at the bottom of the screen on phones and small tablets. */
export function BottomNav() {
  const [pageView] = usePageView();
  const [isMenuOpen, setMenuOpen] = useState(false);

  return (
    <>
      <nav
        aria-label="Main"
        className="flex flex-none border-t border-line-strong bg-surface p-1 pb-[max(4px,env(safe-area-inset-bottom))]"
      >
        <BottomNavLink href="/" exact icon={<DashboardOutlined />}>
          Dashboard
        </BottomNavLink>
        <BottomNavLink href="/courses" icon={<BookOutlined />}>
          Courses
        </BottomNavLink>
        <BottomNavLink href="/search" icon={<Search />}>
          Search
        </BottomNavLink>
        {pageView === PageView.Student && (
          <Suspense fallback={<span className={itemClasses} />}>
            <TutorButton />
          </Suspense>
        )}
        <button
          type="button"
          aria-haspopup="dialog"
          aria-expanded={isMenuOpen}
          onClick={() => setMenuOpen(true)}
          className={`${itemClasses} text-fg-muted`}
        >
          <PersonOutlined />
          Profile
        </button>
      </nav>

      <Drawer
        anchor="bottom"
        open={isMenuOpen}
        onClose={() => setMenuOpen(false)}
        slotProps={{
          paper: {
            role: "dialog",
            "aria-label": "Profile and more",
            className:
              "rounded-t-sheet p-3 pb-[max(12px,env(safe-area-inset-bottom))]",
            sx: { maxHeight: "85dvh" },
          },
        }}
      >
        <Suspense fallback={<LoadingState />}>
          <ProfileMenu onClose={() => setMenuOpen(false)} />
        </Suspense>
      </Drawer>
    </>
  );
}

function TutorButton() {
  const isOpen = useAITutorStore((state) => state.showChat);
  const open = useAITutorStore((state) => state.openChat);
  const hasNews = useAITutorStore((state) => state.notice !== null) && !isOpen;
  if (!usePublicSettings().isOn("ai.tutor.available")) return null;

  return (
    <button
      type="button"
      aria-haspopup="dialog"
      aria-expanded={isOpen}
      onClick={open}
      className={`${itemClasses} text-fg-muted`}
    >
      <Badge variant="dot" color="error" invisible={!hasNews}>
        <ChatOutlined />
      </Badge>
      Tutor
      {hasNews && <span className="sr-only">, new message</span>}
    </button>
  );
}

/** Everything of the sidebar that has no place in the bottom navigation. */
function ProfileMenu({ onClose }: { onClose: () => void }) {
  const { userId, canSwitchView, courses, coursesTitle } = useShellData();
  const signOut = useSignOut();

  return (
    <>
      <UserBox userId={userId} onNavigate={onClose} />
      <div className="mx-2.5 flex flex-col gap-1 border-t border-line py-2">
        <GamificationGuard feature="items">
          <NavItem
            href="/items"
            icon={<StorefrontOutlined />}
            onClick={onClose}
          >
            Items
          </NavItem>
        </GamificationGuard>
        <NavItem
          href="/settings/notification"
          icon={<SettingsOutlined />}
          onClick={onClose}
        >
          Settings
        </NavItem>
        <AdminNavItem onClick={onClose} />
        {canSwitchView && <SwitchViewButton onSwitch={onClose} />}
        <NavButton icon={<Logout />} onClick={signOut}>
          Sign out
        </NavButton>
      </div>
      {courses.length > 0 && (
        <div className="mx-2.5 flex flex-col gap-1 border-t border-line py-2">
          <h2 className="px-3 pt-1 text-sm text-fg-muted">{coursesTitle}</h2>
          {courses.map(({ id, title }) => (
            <NavItem
              key={id}
              href={`/courses/${id}`}
              icon={<BookOutlined />}
              onClick={onClose}
            >
              {title}
            </NavItem>
          ))}
        </div>
      )}
      <LegalLinks className="mx-2.5 border-t border-line px-1 pt-2" />
    </>
  );
}

function BottomNavLink({
  href,
  icon,
  exact = false,
  children,
}: {
  href: string;
  icon: ReactNode;
  exact?: boolean;
  children: ReactNode;
}) {
  const isActive = useIsActive(href, exact);
  return (
    <Link
      href={href}
      aria-current={isActive ? "page" : undefined}
      className={`${itemClasses} ${
        isActive ? "font-bold text-nav-active" : "text-fg-muted"
      }`}
    >
      {icon}
      {children}
    </Link>
  );
}
