import "@/styles/globals.css";
import "@fontsource-variable/quicksand";
import "@fontsource/roboto/300.css";
import "@fontsource/roboto/400.css";
import "@fontsource/roboto/500.css";
import "@fontsource/roboto/700.css";
import "@fontsource/roboto-mono/400.css";
import "@fontsource/roboto-mono/500.css";

import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { createBrowserRouter } from "react-router";
import { RouterProvider } from "react-router/dom";
import { StartError } from "@/components/StartError";
import { loadConfig } from "./config";
import { routes } from "./routes";
import { claimTab, hasSignedOut } from "./tab";

// After an update the server no longer has the files an open page refers to.
// Loading the page again gets the new version; once, in case that isn't it.
window.addEventListener("vite:preloadError", (event) => {
  const last = Number(sessionStorage.getItem("reloadedAt") ?? 0);
  if (Date.now() - last < 60_000) return;
  event.preventDefault();
  sessionStorage.setItem("reloadedAt", String(Date.now()));
  window.location.reload();
});

// "Back" can show a page as it was, without loading it.
window.addEventListener("pageshow", (event) => {
  if (event.persisted && hasSignedOut()) window.location.reload();
});

const root = createRoot(document.getElementById("root")!);

Promise.all([loadConfig(), claimTab()]).then(
  () =>
    root.render(
      <StrictMode>
        <RouterProvider router={createBrowserRouter(routes)} />
      </StrictMode>,
    ),
  (error: Error) => root.render(<StartError error={error} />),
);
