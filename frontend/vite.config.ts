import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { existsSync } from "node:fs";
import path from "node:path";
import { defaultAllowedOrigins, defineConfig } from "vite";
import { codingameCss } from "./scripts/vite/codingameCss.ts";
import { licenses } from "./scripts/vite/licenses.ts";
import { officeViewerPolicy } from "./scripts/vite/officeViewerPolicy.ts";
import { relay } from "./scripts/vite/relay.ts";
import { relayCompiler } from "./scripts/vite/relayCompiler.ts";
import { runtimeConfig } from "./scripts/vite/runtimeConfig.ts";

const pages = ["index.html", "office-viewer.html", "silent-sign-in.html"]
  .map((name) => path.join(import.meta.dirname, name))
  .filter(existsSync);

export default defineConfig({
  plugins: [
    relayCompiler(),
    relay(),
    react(),
    tailwindcss(),
    codingameCss(),
    runtimeConfig(),
    officeViewerPolicy(),
    licenses(),
  ],
  resolve: {
    tsconfigPaths: true,
  },
  worker: { format: "es" },
  server: {
    port: 3005,
    strictPort: true,
    // The sandboxed frame for Office files has the origin "null".
    cors: { origin: [defaultAllowedOrigins, "null"] },
  },
  build: {
    target: "es2023",
    rolldownOptions: { input: pages },
    // Monaco and the HyLiMo language server, which load on demand.
    chunkSizeWarningLimit: 8000,
  },
});
