import type { Plugin } from "vite";

/**
 * What the sandboxed frame for Office files may do. docker/nginx.conf sends a
 * stricter version as a header; this copy inside the page still holds when a
 * proxy replaces the headers.
 */
const policy = [
  "default-src 'none'",
  "script-src 'self' 'wasm-unsafe-eval'",
  "worker-src blob:",
  "style-src 'unsafe-inline'",
  "img-src blob: data:",
  "font-src 'self' data: blob:",
  "form-action 'none'",
  "base-uri 'none'",
].join("; ");

export function officeViewerPolicy(): Plugin {
  return {
    name: "meitrex:office-viewer-policy",
    apply: "build",
    transformIndexHtml: {
      order: "post",
      handler: (_html, { path }) =>
        path.endsWith("/office-viewer.html")
          ? [
              {
                tag: "meta",
                attrs: {
                  "http-equiv": "Content-Security-Policy",
                  content: policy,
                },
                injectTo: "head-prepend",
              },
            ]
          : [],
    },
  };
}
