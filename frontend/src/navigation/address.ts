/**
 * Path within the app that a link leads to, or undefined if it leads to
 * another site or is something like "mailto:".
 */
export function toAppPath(href: string, base = window.location.href) {
  const url = URL.parse(href, base);
  if (url?.origin !== window.location.origin) return undefined;
  // "blob:" addresses have the origin of the page, but no path.
  if (!url.pathname.startsWith("/")) return undefined;
  // Without the scheme and host, "//example.org" would name another site.
  return url.pathname.replace(/^\/+/, "/") + url.search + url.hash;
}
