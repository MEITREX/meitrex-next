// The command ./dev, see docs/development/setup.md
import { createHash } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { join, relative } from "node:path";
import { createInterface } from "node:readline";
import { parseArgs } from "node:util";
import { agentEnv, CORE_ENV, coreEnv, demoEnv, frontendEnv, ISSUER, LOGS, PASSWORD, PORTS, REPOSITORIES, ROOT, url, usesStandIn, WORK } from "./config.mjs";
import { checkPorts, checkTools } from "./checks.mjs";
import { buildDocproc, databaseId, deleteServices, dockerHost, provideBuildImages, startDocproc, startServices, stopDocproc, stopServices } from "./docker.mjs";
import { build, launch } from "./jvm.mjs";
import { answers, ask, bold, Explained, isRunning, logName, pause, red, run, say, startForGood, stop, stopAll } from "./processes.mjs";

const HELP = `Usage: ./dev [command] [options]

  up               start everything and load the demo data (default); Ctrl+C ends it, the containers keep running
  stop             stop everything, also the containers; the data stays
  reset            stop everything and delete the data; asks first, --yes does not
  seed             add what is missing of the demo data
  token <user>     print an access token for the GraphQL API; users: admin, lecturer, tutor, student1, student2

Options of up:
  --with <parts>   more parts, separated by commas:
                     docproc       previews and texts of uploaded files
                     programming   programming exercises with automatic grading
                     ai            tutor and search; with a stand-in for the model unless deploy/compose/.env names one
  --all            all of them
  --debug          the core accepts a debugger on port ${PORTS.debug.number}
  --no-core        leave out the core, because you start it from your IDE

Ports and other settings: deploy/compose/.env, see .env.example next to it. Guide: docs/development/setup.md`;

const PARTS = ["docproc", "programming", "ai"];
const FRONTEND = join(ROOT, "frontend");
const LOCK = join(WORK, "dev.pid");
const NOTES = join(WORK, "notes.json");

const notes = () => (existsSync(NOTES) ? JSON.parse(readFileSync(NOTES, "utf8")) : {});
const note = (changes) => writeFileSync(NOTES, JSON.stringify({ ...notes(), ...changes }, null, 2));

/** The process id of another ./dev in this directory. */
async function otherDev() {
  if (!existsSync(LOCK)) return undefined;
  const id = readFileSync(LOCK, "utf8").trim();
  return (await ask("ps", "-o", "args=", "-p", id))?.includes("dev.mjs") ? Number(id) : undefined;
}

async function installFrontend(pnpm) {
  // packages contain programs, which differ between a computer and a dev container on it
  const hash = createHash("sha256").update(`${process.platform} ${process.arch}`);
  for (const name of ["package.json", "pnpm-lock.yaml", "pnpm-workspace.yaml"]) hash.update(readFileSync(join(FRONTEND, name)));
  const installed = hash.digest("hex");
  if (existsSync(join(FRONTEND, "node_modules/.modules.yaml")) && notes().installed === installed) return;
  say("frontend", "Installing packages ...");
  await run("packages", "Installing the packages of the frontend", pnpm[0], [...pnpm.slice(1), "install", "--frozen-lockfile"], { cwd: FRONTEND, env: PNPM_ENV, show: (line) => /ERR_|ERROR/.test(line) });
  note({ installed });
}
/** No questions: there is nobody to answer them. */
const PNPM_ENV = { COREPACK_ENABLE_DOWNLOAD_PROMPT: "0", CI: "true" };

function startFrontend(pnpm) {
  const port = String(PORTS.frontend.number);
  // "[console" is what browsers report; it is in the browser already
  const show = (line) => /error|warn/i.test(line) && !line.includes("[console");
  return startForGood("frontend", pnpm[0], [...pnpm.slice(1), "dev", "--port", port], { cwd: FRONTEND, env: { ...frontendEnv(), ...PNPM_ENV, CI: "" }, show });
}

const seed = () => run("demo", "Loading the demo data", process.execPath, [join(ROOT, "tools/demo-data/seed.mjs")], { env: demoEnv(), show: (line) => !line.startsWith("Done.") });

/** Once per database, and again for a part that was not there. What people have changed since is left alone. */
async function seedOnce(parts) {
  const database = await databaseId();
  const seeded = notes().seeded?.database === database ? notes().seeded.parts : [];
  const wanted = ["courses", ...(parts.has("programming") ? ["programming"] : [])];
  if (wanted.every((part) => seeded.includes(part))) return;
  say("demo", "Loading the demo data ...");
  await seed();
  note({ seeded: { database, parts: wanted } });
}

/** Builds, starts and restarts the core. */
class Core {
  constructor(parts, options) {
    this.env = coreEnv(parts);
    this.projects = ["app", ...(parts.has("programming") ? ["build-agent"] : [])];
    this.options = options;
  }

  build() {
    return build(this.projects);
  }

  /** True once it answers. */
  async start() {
    const options = this.options.debug ? [`-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:${PORTS.debug.number}`] : [];
    // expected at every start with an existing database
    const show = (line) => /\s(ERROR|WARN)\s|^APPLICATION FAILED|^Description:|^Action:/.test(line) && !/extension "\w+" already exists/.test(line);
    const program = launch("core", "app", { env: this.env, options, show });
    this.program = program;
    const ready = await answers(url("core", "/actuator/health/readiness"), { alive: () => isRunning(program) });
    if (!ready && !program.stopping) this.explain(program);
    return ready;
  }

  explain({ lines }) {
    if (lines.some((line) => /checksum mismatch|failed to validate|Migrations have failed validation/i.test(line))) {
      say("core", `${red("A database migration has changed since your database was made.")} Stop with Ctrl+C, then: ./dev reset && ./dev`);
    } else {
      const cause = lines.findLast((line) => line.startsWith("Caused by"));
      say("core", `${cause ?? "It says no reason."}\nCorrect it, then press r and Enter.`);
    }
  }

  /** The old one runs until the new one is compiled. */
  async restart() {
    if (this.busy) return;
    this.busy = true;
    const since = Date.now();
    say("core", "Building ...");
    if (await this.build()) {
      await stop(this.program);
      if (await this.start()) say("core", `Restarted in ${seconds(since)}`);
    } else say("core", red(this.program && isRunning(this.program) ? "Does not compile; the old version keeps running." : "Does not compile."));
    this.busy = false;
  }
}

/** Waits for all, and says every minute for what, because downloads can take long. */
async function patiently(tasks) {
  const open = new Set(Object.keys(tasks));
  const reminder = setInterval(() => say("", `Still at work: ${[...open].join(", ")}. What they do is in ${relative(ROOT, LOGS)}`), 60_000);
  try {
    await Promise.all(Object.entries(tasks).map(([name, task]) => task.then(() => open.delete(name))));
  } finally {
    clearInterval(reminder);
  }
}

const seconds = (since) => `${Math.round((Date.now() - since) / 1000)} s`;

async function up(options) {
  const since = Date.now();
  const parts = new Set(options.all ? PARTS : (options.with ?? []).flatMap((list) => list.split(",")).map((part) => part.trim()).filter(Boolean));
  for (const part of parts) if (!PARTS.includes(part)) throw new Explained(`There is no part "${part}". Parts: ${PARTS.join(", ")}`);
  const withCore = !options["no-core"];
  mkdirSync(LOGS, { recursive: true });

  const other = await otherDev();
  if (other) throw new Explained(`./dev is running here already (process ${other}). End it with Ctrl+C or ./dev stop.`);
  const pnpm = await checkTools(parts);
  await checkPorts([
    ...["frontend", "keycloak", "storage", "storageConsole", "postgres", "docproc"],
    ...(withCore ? ["core"] : []),
    ...(withCore && options.debug ? ["debug"] : []),
    ...(parts.has("programming") ? ["agent"] : []),
    ...(parts.has("ai") && usesStandIn ? ["model"] : []),
  ]);
  writeFileSync(LOCK, String(process.pid));

  const core = new Core(parts, options);
  writeFileSync(CORE_ENV, Object.entries(core.env).map(([name, value]) => `${name}=${value}\n`).join(""));

  say("services", "Starting database, storage and sign-in ...");
  if (!notes().built) say("core", "Building, which takes some minutes the first time because everything is downloaded ...");
  if (parts.has("docproc")) say("docproc", "Building the image ...");
  const built = withCore || parts.has("programming") ? core.build() : Promise.resolve(true);
  const frontend = installFrontend(pnpm).then(() => startFrontend(pnpm));
  // one after the other, because both are changes to the same Compose project
  const services = startServices().then(() => (parts.has("docproc") ? buildDocproc().then(startDocproc) : stopDocproc()));
  const images = parts.has("programming") ? provideBuildImages() : Promise.resolve();
  if (parts.has("ai") && usesStandIn) startForGood("model", process.execPath, [join(import.meta.dirname, "model.mjs")], { env: { MODEL_PORT: String(PORTS.model.number) } });
  await patiently({ services, frontend, images, core: built });

  let ready = false;
  if (!(await built)) say("core", red("Does not compile. Correct it, then press r and Enter."));
  else {
    note({ built: true });
    if (withCore) ready = await core.start();
  }
  readKeys(withCore && core);
  if (!withCore) say("core", `Waiting for the core that you start, with the environment from .dev/core.env ...`);
  while (!ready) {
    await pause(500);
    ready = (await answers(url("core", "/actuator/health/readiness"), { seconds: 3600 })) && !core.busy;
  }

  if (parts.has("programming")) await startAgent();
  if (parts.has("docproc") && !(await answers(url("docproc", "/readyz"), { seconds: 60 }))) say("docproc", red("Does not answer."));
  const page = await frontend;
  if (!(await answers(url("frontend"), { seconds: 60, alive: () => isRunning(page) }))) throw new Explained(`The frontend has not started, see ${logName("frontend")}`);
  await seedOnce(parts).catch((error) => say("demo", `${red("The demo data is incomplete.")} ${error.message}\nTry again: ./dev seed`));
  summary(parts, withCore, options, since);
}

async function startAgent() {
  const env = { ...agentEnv(), DOCKER_HOST: (await dockerHost()) ?? "" };
  // it asks for work while the core restarts
  const agent = launch("agent", "build-agent", { env, show: (line) => /\s(ERROR|WARN)\s/.test(line) && !line.includes("Cannot get jobs") });
  if (!(await answers(url("agent", "/actuator/health/readiness"), { seconds: 60, alive: () => isRunning(agent) }))) say("agent", red("Does not answer."));
}

function summary(parts, withCore, options, since) {
  const rows = [
    ["Application", bold(url("frontend"))],
    ["", ""],
    ["admin", "administrator of the platform"],
    ["lecturer", "lecturer of the three demo courses"],
    ["tutor", "tutor in two of them"],
    ["student1", "student with much progress"],
    ["student2", "student with less"],
    ["Password", `${bold(PASSWORD)} for all`],
    ["", ""],
    ["GraphQL", `${url("core", "/graphql")}, token: ./dev token lecturer`],
    ["Sign-in", `${url("keycloak")}, admin / admin`],
    ["Logs", ".dev/logs"],
    ...(parts.has("ai") ? [["Tutor", usesStandIn ? "answers from a stand-in, not from a language model" : "uses the model from deploy/compose/.env"]] : []),
    ...(options.debug ? [["Debugger", `localhost:${PORTS.debug.number}`]] : []),
    ["", ""],
    ...(withCore ? [["r + Enter", "rebuild and restart the core after a change in backend"]] : []),
    ["Ctrl+C", "end; the containers keep running for the next start"],
  ];
  console.log(`\n${bold("  MEITREX is ready")} (${seconds(since)})\n\n${rows.map(([name, text]) => (name ? `  ${name.padEnd(12)} ${text}` : "")).join("\n")}\n`);
}

function readKeys(core) {
  createInterface({ input: process.stdin }).on("line", (line) => {
    if (line.trim() !== "r") return;
    if (core) core.restart();
    else say("core", "Runs outside of ./dev, so restart it there.");
  });
}

/** Ends another ./dev in this directory, and the containers. */
async function stopEverything() {
  const other = await otherDev();
  if (other) {
    process.kill(other, "SIGTERM");
    while (await otherDev()) await pause(200);
  }
}

async function reset({ yes }) {
  if (!yes) {
    if (!process.stdin.isTTY) throw new Explained("This deletes the development data. Confirm it with --yes.");
    const questions = createInterface({ input: process.stdin, output: process.stdout });
    const answer = await new Promise((resolve) => questions.question("Delete all courses, users and files of the development system? [y/N] ", resolve));
    questions.close();
    if (!/^y(es)?$/i.test(answer.trim())) return console.log("Nothing deleted.");
  }
  await stopEverything();
  await deleteServices();
  rmSync(REPOSITORIES, { recursive: true, force: true });
  if (existsSync(NOTES)) note({ seeded: undefined });
  console.log("Deleted. ./dev starts with fresh demo data.");
}

async function token(user) {
  if (!user) throw new Explained("Whose token? For example: ./dev token lecturer");
  const body = new URLSearchParams({ grant_type: "password", client_id: "frontend", scope: "openid", username: user, password: PASSWORD });
  const response = await fetch(`${ISSUER}/protocol/openid-connect/token`, { method: "POST", body }).catch(() => undefined);
  if (!response) throw new Explained(`The sign-in does not answer at ${url("keycloak")}. Is ./dev running?`);
  const answer = await response.json();
  if (!answer.access_token) throw new Explained(`No token for "${user}": ${answer.error_description ?? answer.error}`);
  console.log(answer.access_token);
}

let ending = false;
async function end(code) {
  if (ending) return;
  ending = true;
  await stopAll();
  if (existsSync(LOCK) && readFileSync(LOCK, "utf8") === String(process.pid)) rmSync(LOCK);
  process.exit(code);
}

async function main() {
  const { values, positionals } = parseArgs({
    allowPositionals: true,
    options: {
      with: { type: "string", multiple: true },
      all: { type: "boolean" },
      debug: { type: "boolean" },
      "no-core": { type: "boolean" },
      yes: { type: "boolean", short: "y" },
      help: { type: "boolean", short: "h" },
    },
  });
  const [command = "up", argument] = positionals;
  if (values.help || command === "help") return console.log(HELP);
  mkdirSync(WORK, { recursive: true });
  switch (command) {
    case "up":
      for (const signal of ["SIGINT", "SIGTERM", "SIGHUP"]) {
        process.on(signal, () => {
          if (!ending) console.log("\nStopping ...");
          end(0);
        });
      }
      await up(values);
      return "keep running";
    case "stop":
      await stopEverything();
      return stopServices();
    case "reset":
      return reset(values);
    case "seed":
      return seed();
    case "token":
      return token(argument);
    default:
      throw new Explained(`There is no command "${command}".\n\n${HELP}`);
  }
}

try {
  if ((await main()) !== "keep running") process.exit(0);
} catch (error) {
  if (!ending) {
    const usage = error.code?.startsWith?.("ERR_PARSE_ARGS");
    console.error(error instanceof Explained || usage ? `\n${error.message}` : error);
    await end(1);
  }
}
