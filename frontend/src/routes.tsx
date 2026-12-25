import {
  type ComponentType,
  createContext,
  lazy,
  type LazyExoticComponent,
  type ReactNode,
  Suspense,
  useContext,
} from "react";
import {
  Navigate,
  Outlet,
  type RouteObject,
  useResolvedPath,
  useRouteError,
} from "react-router";
import { AppShell } from "@/components/AppShell";
import { NotFoundPage, RouteError } from "@/components/RouteError";
import { StartError } from "@/components/StartError";
import { PageLoading } from "@/components/PageLoading";

const InLayout = createContext(false);

/**
 * All addresses of the app. Pages are loaded when they are opened for the
 * first time; names of variable parts are those that `useParams` returns.
 */
const pages: RouteObject[] = [
  { index: true, ...page(() => import("@/app/(dashboard)/page")) },

  { path: "courses", ...page(() => import("@/app/courses/page")) },
  {
    path: "courses/create",
    ...page(() => import("@/app/courses/create/page")),
  },
  {
    path: "courses/:courseId",
    ...layout(() => import("@/app/courses/[courseId]/layout")),
    children: [
      { index: true, ...page(() => import("@/app/courses/[courseId]/page")) },
      {
        path: "assignment/:assignmentId",
        ...page(
          () =>
            import("@/app/courses/[courseId]/assignment/[assignmentId]/page"),
        ),
      },
      {
        path: "chapters",
        ...page(() => import("@/app/courses/[courseId]/chapters/page")),
      },
      {
        path: "flashcards/due",
        ...page(() => import("@/app/courses/[courseId]/flashcards/due/page")),
      },
      {
        path: "flashcards/:flashcardSetId",
        ...page(
          () =>
            import("@/app/courses/[courseId]/flashcards/[flashcardSetId]/page"),
        ),
      },
      {
        path: "forum",
        ...page(() => import("@/app/courses/[courseId]/forum/page")),
      },
      {
        path: "forum/create",
        ...page(() => import("@/app/courses/[courseId]/forum/create/page")),
      },
      {
        path: "forum/:threadId",
        ...page(() => import("@/app/courses/[courseId]/forum/[threadId]/page")),
      },
      {
        path: "leaderboard",
        ...page(() => import("@/app/courses/[courseId]/leaderboard/page")),
      },
      {
        path: "media/:mediaId",
        ...layout(
          () => import("@/app/courses/[courseId]/media/[mediaId]/layout"),
        ),
        children: [
          {
            index: true,
            ...page(
              () => import("@/app/courses/[courseId]/media/[mediaId]/page"),
            ),
          },
          {
            path: "forum",
            ...page(
              () =>
                import("@/app/courses/[courseId]/media/[mediaId]/forum/page"),
            ),
          },
          {
            path: "forum/create",
            ...page(
              () =>
                import("@/app/courses/[courseId]/media/[mediaId]/forum/create/page"),
            ),
          },
          {
            path: "forum/:threadId",
            ...page(
              () =>
                import("@/app/courses/[courseId]/media/[mediaId]/forum/[threadId]/page"),
            ),
          },
        ],
      },
      {
        path: "members",
        ...page(() => import("@/app/courses/[courseId]/members/page")),
      },
      {
        path: "programming/new",
        ...page(() => import("@/app/courses/[courseId]/programming/new/page")),
      },
      {
        path: "programming/:assessmentId/edit",
        ...page(
          () =>
            import("@/app/courses/[courseId]/programming/[assessmentId]/edit/page"),
        ),
      },
      {
        path: "progress",
        ...page(() => import("@/app/courses/[courseId]/progress/page")),
      },
      {
        path: "quiz/:quizId",
        ...page(() => import("@/app/courses/[courseId]/quiz/[quizId]/page")),
      },
      {
        path: "scoreboard",
        ...page(() => import("@/app/courses/[courseId]/scoreboard/page")),
      },
      {
        path: "settings",
        ...page(() => import("@/app/courses/[courseId]/settings/page")),
      },
      {
        path: "skills",
        ...page(() => import("@/app/courses/[courseId]/skills/page")),
      },
      {
        path: "statistics",
        ...page(() => import("@/app/courses/[courseId]/statistics/page")),
      },
      {
        path: "submissions",
        ...page(() => import("@/app/courses/[courseId]/submissions/page")),
      },
      {
        path: "submissions/:submissionId",
        ...page(
          () =>
            import("@/app/courses/[courseId]/submissions/[submissionId]/page"),
        ),
      },
      {
        path: "uml/:umlId",
        ...page(() => import("@/app/courses/[courseId]/uml/[umlId]/page")),
      },
    ],
  },

  {
    path: "items",
    ...layout(() => import("@/app/items/layout")),
    children: [
      { index: true, ...goTo("/items/inventory/picture") },
      { path: "inventory", ...goTo("/items/inventory/picture") },
      {
        path: "inventory/:category",
        ...page(() => import("@/app/items/inventory/[category]/page")),
      },
      { path: "shop", ...goTo("/items/shop/picture") },
      {
        path: "shop/:category",
        ...page(() => import("@/app/items/shop/[category]/page")),
      },
      { path: "lottery", ...page(() => import("@/app/items/lottery/page")) },
    ],
  },

  { path: "profile", ...goTo("/profile/general") },
  {
    ...layout(() => import("@/app/profile/(own)/layout")),
    children: [
      {
        path: "profile/general",
        ...page(() => import("@/app/profile/(own)/general/page")),
      },
      {
        path: "profile/forum",
        ...page(() => import("@/app/profile/(own)/forum/page")),
      },
      {
        path: "profile/achievements",
        ...page(() => import("@/app/profile/(own)/achievements/page")),
      },
      {
        path: "profile/leaderboard",
        ...page(() => import("@/app/profile/(own)/leaderboard/page")),
      },
    ],
  },
  {
    path: "profile/:userId",
    ...page(() => import("@/app/profile/[userId]/page")),
  },

  {
    path: "settings",
    ...layout(() => import("@/app/settings/layout")),
    children: [
      { index: true, ...goTo("/settings/notification") },
      {
        path: "gamification",
        ...page(() => import("@/app/settings/gamification/page")),
      },
      {
        path: "notification",
        ...page(() => import("@/app/settings/notification/page")),
      },
      {
        path: "nickname",
        ...page(() => import("@/app/settings/nickname/page")),
      },
      { path: "data", ...page(() => import("@/app/settings/data/page")) },
    ],
  },

  { path: "search", ...page(() => import("@/app/search/page")) },
  {
    path: "admin",
    ...layout(() => import("@/app/admin/layout")),
    children: [
      { index: true, ...goTo("/admin/settings") },
      {
        path: "settings",
        ...page(() => import("@/app/admin/settings/page")),
      },
      { path: "users", ...page(() => import("@/app/admin/users/page")) },
    ],
  },
  { path: "imprint", ...page(() => import("@/app/imprint/page")) },
  { path: "privacy", ...page(() => import("@/app/privacy/page")) },
  { path: "*", element: <NotFoundPage /> },
];

export const routes: RouteObject[] = [
  {
    element: (
      <AppShell>
        <Outlet />
      </AppShell>
    ),
    errorElement: <ShellError />,
    hydrateFallbackElement: <></>,
    // Errors of pages are shown inside of the shell.
    children: [{ errorElement: <RouteError />, children: pages }],
  },
];

function ShellError() {
  return <StartError error={useRouteError() as Error} />;
}

function page(load: () => Promise<{ default: ComponentType }>) {
  const Page = lazy(load);
  return {
    loader: preload(load),
    element: (
      <Segment>
        <Page />
      </Segment>
    ),
  };
}

function layout(
  load: () => Promise<{ default: ComponentType<{ children: ReactNode }> }>,
) {
  const Layout: LazyExoticComponent<ComponentType<{ children: ReactNode }>> =
    lazy(load);
  return {
    loader: preload(load),
    element: (
      <Segment>
        <Layout>
          <InLayout value>
            <Outlet />
          </InLayout>
        </Layout>
      </Segment>
    ),
  };
}

function goTo(address: string) {
  return { element: <Navigate to={address} replace /> };
}

/**
 * Starts to load the code of a page and of the layouts around it at the same
 * time, without making the navigation wait for it.
 */
function preload(load: () => Promise<unknown>) {
  return () => {
    // `lazy` reports the error when the component is shown.
    load().catch(() => {});
    return null;
  };
}

/**
 * Gives a page a new state when a variable part of its address changes, and
 * shows that it is loading instead of keeping the previous page. Pages need no
 * loading state of their own; the shell and the layouts around them stay.
 */
function Segment({ children }: { children: ReactNode }) {
  const { pathname } = useResolvedPath(".");
  const isInLayout = useContext(InLayout);
  return (
    <Suspense key={pathname} fallback={<PageLoading hasTitle={!isInLayout} />}>
      {children}
    </Suspense>
  );
}
