import type { currentViewQuery } from "@/__generated__/currentViewQuery.graphql";
import { createContext, type ReactNode, useContext, useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";

export enum PageView {
  Student = "Student",
  Lecturer = "Lecturer",
}

const PageViewContext = createContext<
  [PageView, (value: PageView) => void] | null
>(null);

/** Several people may use the same browser. */
const storageKey = (userId: string) => `meitrex-view:${userId}`;

/**
 * Whether the pages are shown as students see them or for teaching. Everybody
 * who can teach starts with the latter, until they choose the other one.
 */
export function PageViewProvider({ children }: { children: ReactNode }) {
  const { currentUserInfo } = useLazyLoadQuery<currentViewQuery>(
    graphql`
      query currentViewQuery {
        currentUserInfo {
          id
          realmRoles
          courseMemberships {
            course {
              id
            }
            role
          }
        }
      }
    `,
    {},
  );
  const { id, realmRoles, courseMemberships } = currentUserInfo;
  const [choice, setChoice] = useState(() =>
    localStorage.getItem(storageKey(id)),
  );

  const canTeach =
    realmRoles.includes("SUPER_USER") ||
    realmRoles.includes("COURSE_CREATOR") ||
    courseMemberships.some(
      ({ role }) => role === "TUTOR" || role === "ADMINISTRATOR",
    );
  const pageView =
    canTeach && choice !== PageView.Student
      ? PageView.Lecturer
      : PageView.Student;

  function setPageView(value: PageView) {
    // Not a choice yet for those who have no other view.
    if (!canTeach) return;
    localStorage.setItem(storageKey(id), value);
    setChoice(value);
  }

  return (
    <PageViewContext value={[pageView, setPageView]}>
      {children}
    </PageViewContext>
  );
}

export function usePageView() {
  return useContext(PageViewContext)!;
}
