// Addresses and settings of everything ./dev starts. The one place besides the Compose files that knows them.
import { existsSync, readFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { parseEnv } from "node:util";

export const ROOT = resolve(import.meta.dirname, "../..");
/** What ./dev writes: logs, git repositories of programming exercises, notes. Ignored by git. */
export const WORK = join(ROOT, ".dev");
export const LOGS = join(WORK, "logs");
export const REPOSITORIES = join(WORK, "git");
export const CORE_ENV = join(WORK, "core.env");

export const ENV_FILE = join(ROOT, "deploy/compose/.env");
const file = existsSync(ENV_FILE) ? parseEnv(readFileSync(ENV_FILE, "utf8")) : {};
/** As in Compose, the shell wins over the file. */
const setting = (name, fallback) => process.env[name] || file[name] || fallback;

/** Own project, so that the data of the finished containers (compose.yaml) stays separate. */
export const PROJECT = setting("COMPOSE_PROJECT_NAME", "meitrex-dev");
export const PASSWORD = "meitrex-demo";

const port = (name, fallback, what) => ({ name, what, number: Number(setting(name, fallback)) });
export const PORTS = {
  frontend: port("FRONTEND_PORT", 3005, "the web application"),
  core: port("CORE_PORT", 8080, "the core"),
  keycloak: port("KEYCLOAK_PORT", 9009, "the sign-in"),
  storage: port("STORAGE_PORT", 9000, "the file storage"),
  storageConsole: port("STORAGE_CONSOLE_PORT", 9001, "the console of the file storage"),
  postgres: port("POSTGRES_PORT", 5432, "the database"),
  docproc: port("DOCPROC_PORT", 8092, "document processing"),
  agent: port("BUILD_AGENT_PORT", 8090, "the build agent"),
  model: port("MODEL_PORT", 4010, "the stand-in for a language model"),
  debug: port("DEBUG_PORT", 5005, "the debugger"),
};

export const url = (name, path = "") => `http://localhost:${PORTS[name].number}${path}`;
export const ISSUER = url("keycloak", "/realms/meitrex");

/** Language model from .env, or the stand-in. */
export const usesStandIn = !setting("MEITREX_AI_BASE_URL");

export function coreEnv(parts) {
  const on = (part) => String(parts.has(part));
  const passed = Object.keys({ ...file, ...process.env }).filter((name) => /^MEITREX_(AI|DB|STORAGE|KEYCLOAK|PROGRAMMING|DOCPROC)_/.test(name));
  return {
    // only this computer may use a system with public passwords
    SERVER_ADDRESS: "127.0.0.1",
    SERVER_PORT: String(PORTS.core.number),
    // one port less to keep free
    MANAGEMENT_SERVER_PORT: String(PORTS.core.number),
    // do not wait for open requests, such as that of the build agent for work
    SERVER_SHUTDOWN: "immediate",
    TZ: setting("TIME_ZONE", "Europe/Berlin"),
    MEITREX_DB_PASSWORD: "meitrex",
    MEITREX_KEYCLOAK_CLIENT_SECRET: "meitrex-core",
    MEITREX_KEYCLOAK_DELETE_ACCOUNTS: "true",
    MEITREX_STORAGE_ACCESS_KEY: "meitrex",
    MEITREX_STORAGE_SECRET_KEY: "meitrex-storage",
    MEITREX_DOCPROC_TOKEN: "meitrex-docproc",
    MEITREX_PROGRAMMING_TOKEN_KEY: "bWVpdHJleC1kZW1vLWtleS1kby1ub3QtdXNlLWl0ISE=",
    ...(usesStandIn && {
      MEITREX_AI_API_KEY: "none",
      MEITREX_AI_MODELS_CHAT: "chat",
      MEITREX_AI_MODELS_EMBEDDING: "embedding",
    }),
    ...Object.fromEntries(passed.map((name) => [name, setting(name)]).filter(([, value]) => value)),
    ...(usesStandIn && { MEITREX_AI_BASE_URL: url("model", "/v1") }),
    MEITREX_PUBLIC_URL: url("frontend"),
    MEITREX_DB_URL: `jdbc:postgresql://localhost:${PORTS.postgres.number}/meitrex`,
    MEITREX_OIDC_ISSUER: ISSUER,
    MEITREX_KEYCLOAK_URL: url("keycloak"),
    MEITREX_STORAGE_ENDPOINT: url("storage"),
    MEITREX_DOCPROC_URL: url("docproc"),
    MEITREX_DOCPROC_ENABLED: on("docproc"),
    MEITREX_AI_ENABLED: on("ai"),
    MEITREX_PROGRAMMING_ENABLED: on("programming"),
    MEITREX_PROGRAMMING_PUBLIC_URL: url("core"),
    MEITREX_PROGRAMMING_REPOSITORIES_PATH: REPOSITORIES,
    MEITREX_PROGRAMMING_AGENT_SECRET: setting("MEITREX_BUILD_AGENT_SECRET", "meitrex-build-agent"),
    ...(setting("CORE_CONFIG_JSON") && { SPRING_APPLICATION_JSON: setting("CORE_CONFIG_JSON") }),
  };
}

export const agentEnv = () => ({
  SERVER_ADDRESS: "127.0.0.1",
  SERVER_PORT: String(PORTS.agent.number),
  SERVER_SHUTDOWN: "immediate",
  MEITREX_AGENT_CORE_URL: url("core"),
  MEITREX_AGENT_SECRET: setting("MEITREX_BUILD_AGENT_SECRET", "meitrex-build-agent"),
  MEITREX_AGENT_NAME: PROJECT,
  MEITREX_AGENT_EXECUTOR: "docker",
});

export const frontendEnv = () => ({
  MEITREX_GRAPHQL_URL: url("core", "/graphql"),
  MEITREX_GRAPHQL_WS_URL: `ws://localhost:${PORTS.core.number}/graphql-ws`,
  MEITREX_OIDC_AUTHORITY: ISSUER,
});

export const demoEnv = () => ({
  MEITREX_GRAPHQL_URL: url("core", "/graphql"),
  MEITREX_OIDC_AUTHORITY: ISSUER,
  MEITREX_DEMO_PASSWORD: PASSWORD,
});
