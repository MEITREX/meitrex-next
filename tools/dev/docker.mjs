// Database, storage, sign-in and document processing, which run in containers.
import { join } from "node:path";
import { PROJECT, ROOT } from "./config.mjs";
import { ask, run, say } from "./processes.mjs";

const COMPOSE_DIR = join(ROOT, "deploy/compose");
const compose = (...args) => ["compose", "-p", PROJECT, "-f", join(COMPOSE_DIR, "compose.dev.yaml"), "-f", join(COMPOSE_DIR, "compose.source.yaml"), ...args];
const PROBLEM = /\berror: |^error|unhealthy|(access|permission) denied|no space left/i;
const docker = (part, args, options = {}) => run(part, `docker compose ${args[7]}`, "docker", args, { show: (line) => PROBLEM.test(line), ...options });

export const startServices = () => docker("services", compose("up", "--detach", "--wait", "postgres", "rustfs", "keycloak"));

/** Built from the source at every start; Docker does nothing if nothing has changed. */
export const buildDocproc = () => docker("docproc", compose("build", "docproc"));
export const startDocproc = () => docker("docproc", compose("up", "--detach", "--no-deps", "docproc"), { append: true });
export const stopDocproc = () => docker("docproc", compose("stop", "docproc"), { append: true });

export const stopServices = () => docker("services", compose("stop"));
export const deleteServices = () => docker("services", compose("down", "--volumes", "--remove-orphans"));

/** Changes with every new database, so that notes about its content can be told from outdated ones. */
export const databaseId = () => ask("docker", "volume", "inspect", `${PROJECT}_postgres`, "--format", "{{.CreatedAt}}");

/** The images in which exercises are built. Not published for every version, so they are built here if missing. */
export async function provideBuildImages() {
  const names = ["ghcr.io/meitrex/build-java:25", "ghcr.io/meitrex/build-python:3.14"];
  if (await ask("docker", "image", "inspect", ...names)) return;
  say("agent", "Building the images for exercises, which takes some minutes the first time ...");
  await run("images", "Building the images for exercises", "sh", [join(ROOT, "backend/build-agent/images/build.sh")], { show: (line) => /^ERROR/.test(line) });
}

/** The address of the Docker that the command line uses, for programs that only know the default one. */
export const dockerHost = async () => process.env.DOCKER_HOST ?? (await ask("docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"));
