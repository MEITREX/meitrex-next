import { useEffect, useEffectEvent, useMemo, useRef } from "react";
import {
  useLocation,
  useMatches,
  useNavigate,
  useSearchParams as useSearchParamsAndSetter,
} from "react-router";
import { toAppPath } from "./address";

export type Router = {
  push(href: string): void;
  replace(href: string): void;
  back(): void;
};

/**
 * Navigation from code, only within the app. The returned object never
 * changes.
 */
export function useRouter(): Router {
  const navigate = useNavigate();

  return useMemo(() => {
    const go = (href: string, replace: boolean) => {
      const path = toAppPath(href);
      if (path === undefined) throw new Error(`Not a page of the app: ${href}`);
      void navigate(path, { replace });
    };
    return {
      push: (href) => go(href, false),
      replace: (href) => go(href, true),
      back: () => void navigate(-1),
    };
  }, [navigate]);
}

export function usePathname(): string {
  return useLocation().pathname;
}

/** The query of the address; read only. Change it with `useRouter`. */
export function useSearchParams(): URLSearchParams {
  return useSearchParamsAndSetter()[0];
}

/** The part of the address from "#" on, or an empty text. */
export function useHash(): string {
  return useLocation().hash;
}

/**
 * Runs `reload` when somebody follows a link to the page that is open already,
 * for example from a notification about something new on it.
 */
export function useReopened(reload: () => void) {
  const { key, pathname } = useLocation();
  const last = useRef({ key, pathname });
  const onReopen = useEffectEvent(reload);

  useEffect(() => {
    const { key: oldKey, pathname: oldPathname } = last.current;
    last.current = { key, pathname };
    if (key !== oldKey && pathname === oldPathname) onReopen();
  }, [key, pathname]);
}

/**
 * Variable parts of the address, such as `courseId`. Works everywhere in the
 * app, also in the shell around the page.
 */
export function useParams<
  T extends Record<string, string | undefined> = Record<
    string,
    string | undefined
  >,
>(): T {
  return (useMatches().at(-1)?.params ?? {}) as T;
}
