import GamificationGuard from "@/components/gamification-guard/GamificationGuard";
import { PageView, usePageView } from "@/src/currentView";
import { usePublicSettings } from "@/src/publicSettings";
import { useAITutorStore } from "@/stores/aiTutorStore";
import {
  BookOutlined,
  ChatOutlined,
  DashboardOutlined,
  Logout,
  SettingsOutlined,
  StorefrontOutlined,
  SwapHoriz,
} from "@mui/icons-material";
import { IconButton, Skeleton, Tooltip } from "@mui/material";
import { Link } from "@/src/navigation";
import { Suspense } from "react";
import { Brand } from "./Brand";
import { LegalLinks } from "./LegalLinks";
import { AdminNavItem, NavBox, NavButton, NavItem } from "./navigation";
import { Notifications } from "./Notifications";
import { SearchBox } from "./SearchBox";
import { UserBox } from "./UserBox";
import { useShellData } from "./useShellData";
import { useSignOut } from "./useSignOut";

/** Navigation on wide screens. */
export function Sidebar() {
  return (
    <div className="thin-scrollbar flex w-(--mx-sidebar) flex-none flex-col gap-4 overflow-y-auto px-4 py-7">
      <Brand />
      <Suspense fallback={<SidebarSkeleton />}>
        <SidebarContent />
      </Suspense>
      <LegalLinks className="mt-auto justify-center" />
    </div>
  );
}

function SidebarContent() {
  const { userId, isLecturerView, canSwitchView, courses, coursesTitle } =
    useShellData();
  const { isOn } = usePublicSettings();
  const signOut = useSignOut();
  const isTutorOpen = useAITutorStore((state) => state.showChat);
  const toggleTutor = useAITutorStore((state) =>
    state.showChat ? state.closeChat : state.openChat,
  );

  return (
    <>
      <UserBox
        userId={userId}
        actions={
          <div className="flex flex-none">
            <Notifications />
            <Tooltip title="Settings">
              <IconButton
                component={Link}
                href="/settings/notification"
                aria-label="Settings"
              >
                <SettingsOutlined />
              </IconButton>
            </Tooltip>
            <Tooltip title="Sign out">
              <IconButton aria-label="Sign out" onClick={signOut}>
                <Logout />
              </IconButton>
            </Tooltip>
          </div>
        }
      />
      <nav aria-label="Main" className="flex flex-col gap-4">
        <NavBox>
          <SearchBox />
          <div className="mt-1 flex flex-col gap-1">
            <NavItem href="/" exact icon={<DashboardOutlined />}>
              Dashboard
            </NavItem>
            <NavItem href="/courses" exact icon={<BookOutlined />}>
              Courses
            </NavItem>
            <GamificationGuard feature="items">
              <NavItem href="/items" icon={<StorefrontOutlined />}>
                Items
              </NavItem>
            </GamificationGuard>
            {!isLecturerView && isOn("ai.tutor.available") && (
              <NavButton
                icon={<ChatOutlined />}
                expanded={isTutorOpen}
                onClick={toggleTutor}
              >
                Tutor
              </NavButton>
            )}
            <AdminNavItem />
            {canSwitchView && <SwitchViewButton />}
          </div>
        </NavBox>
        {courses.length > 0 && (
          <NavBox title={coursesTitle}>
            {courses.map(({ id, title }) => (
              <NavItem key={id} href={`/courses/${id}`} icon={<BookOutlined />}>
                {title}
              </NavItem>
            ))}
          </NavBox>
        )}
      </nav>
    </>
  );
}

export function SwitchViewButton({ onSwitch }: { onSwitch?: () => void }) {
  const [pageView, setPageView] = usePageView();
  const isLecturerView = pageView === PageView.Lecturer;

  return (
    <NavButton
      icon={<SwapHoriz />}
      onClick={() => {
        setPageView(isLecturerView ? PageView.Student : PageView.Lecturer);
        onSwitch?.();
      }}
    >
      {isLecturerView ? "Switch to student view" : "Switch to lecturer view"}
    </NavButton>
  );
}

function SidebarSkeleton() {
  return (
    <div aria-hidden className="flex flex-col gap-4">
      <Skeleton variant="rounded" height={118} />
      <Skeleton variant="rounded" height={250} />
    </div>
  );
}
