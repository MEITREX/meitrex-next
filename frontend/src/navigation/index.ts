/**
 * Moving between pages. The app uses this module instead of React Router
 * itself, so that addresses behave like links in HTML everywhere: "../forum"
 * is relative to the address in the browser, not to the route of a component.
 */
export { toAppPath } from "./address";
export { Link, type LinkProps } from "./Link";
export { NotFoundError, notFound } from "./notFound";
export {
  useParams,
  usePathname,
  useRouter,
  useSearchParams,
  type Router,
} from "./hooks";
export { useSheetScroll } from "./useSheetScroll";
