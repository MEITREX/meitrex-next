import { loadEnv, type Plugin } from "vite";
import type { AppConfig } from "../../src/config";

/**
 * Serves /config.json from the environment and the .env files while
 * developing. In the container docker/start.sh writes that file; both have to
 * know the same variables.
 */
export function runtimeConfig(): Plugin {
  return {
    name: "meitrex:runtime-config",
    apply: "serve",
    configureServer(server) {
      const { mode, envDir } = server.config;
      const env = envDir ? loadEnv(mode, envDir, "MEITREX_") : process.env;
      const read = (name: string) => env[name]?.trim() || undefined;

      const oidcAuthority = read("MEITREX_OIDC_AUTHORITY");
      if (!oidcAuthority) throw new Error("MEITREX_OIDC_AUTHORITY is not set");

      const config: AppConfig = {
        graphqlUrl: read("MEITREX_GRAPHQL_URL") ?? "/graphql",
        graphqlWsUrl: read("MEITREX_GRAPHQL_WS_URL"),
        oidcAuthority,
        oidcClientId: read("MEITREX_OIDC_CLIENT_ID") ?? "frontend",
        oidcRedirectUrl: read("MEITREX_OIDC_REDIRECT_URL"),
      };
      server.middlewares.use("/config.json", (_request, response) => {
        response.setHeader("Content-Type", "application/json");
        response.setHeader("Cache-Control", "no-store");
        response.end(JSON.stringify(config));
      });
    },
  };
}
