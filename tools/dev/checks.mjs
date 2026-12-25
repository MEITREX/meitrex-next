// What this computer must have, and who occupies a port.
import { connect } from "node:net";
import { ask, bold, Explained } from "./processes.mjs";
import { ENV_FILE, PORTS, PROJECT, ROOT } from "./config.mjs";
import { existsSync } from "node:fs";
import { join, relative } from "node:path";

const atLeast = (version, wanted) => {
  const [have, want] = [version, wanted].map((text) => text.split(".").map(Number));
  for (const [index, number] of want.entries()) if ((have[index] ?? 0) !== number) return (have[index] ?? 0) > number;
  return true;
};

/** Any JDK from 17 on starts Gradle, which then downloads the JDK 25 that compiles and runs the core. */
async function javaProblem() {
  const home = process.env.JAVA_HOME;
  const java = home ? join(home, "bin/java") : "java";
  const version = (await ask(java, "-version"))?.match(/version "(\d+)(?:\.(\d+))?/);
  const major = version && Number(version[1] === "1" ? version[2] : version[1]);
  if (major >= 17) return undefined;
  const found = major ? `Java ${major} is too old` : home && !existsSync(java) ? `JAVA_HOME points to ${home}, where there is no Java` : "Java is missing";
  return `${found}. Install a JDK, version 17 or newer (25 is best): https://adoptium.net`;
}

/** How to call pnpm in the version that frontend/package.json names. */
export async function findPnpm() {
  if (await ask("corepack", "--version")) return ["corepack", "pnpm"];
  // since version 10, pnpm fetches the version of the project itself
  if (atLeast((await ask("pnpm", "--version")) ?? "0", "10")) return ["pnpm"];
  return undefined;
}

export async function checkTools(parts) {
  const [java, pnpm, compose, docker, git] = await Promise.all([
    javaProblem(),
    findPnpm(),
    ask("docker", "compose", "version", "--short"),
    ask("docker", "info", "--format", "{{.ServerVersion}}"),
    ask("git", "--version"),
  ]);
  const problems = [];
  if (!atLeast(process.versions.node, "22.22")) problems.push(`Node.js ${process.versions.node} is too old. Install version 22.22 or newer: https://nodejs.org/en/download`);
  if (!pnpm) problems.push("Corepack is missing, which fetches pnpm. Run: npm install --global corepack");
  if (java) problems.push(java);
  if (!(await ask("docker", "--version"))) problems.push("Docker is missing. Install it: https://docs.docker.com/get-started/get-docker/");
  else {
    if (!docker) problems.push("Docker does not answer. Start it; on Linux, your user may also have to be in the group \"docker\".");
    if (!compose) problems.push("Docker Compose is missing. Install the plugin: https://docs.docker.com/compose/install/");
    else if (!atLeast(compose.replace(/^v/, "").split(/[^\d.]/)[0], "2.24.4")) problems.push(`Docker Compose ${compose} is too old. Install version 2.24.4 or newer: https://docs.docker.com/compose/install/`);
  }
  if (parts.has("programming") && !git) problems.push("Git is missing, which the demo data of programming exercises needs: https://git-scm.com/downloads");
  if (problems.length) throw new Explained(`Something is missing on this computer:\n${problems.map((text) => `  - ${text}`).join("\n")}`);
  return pnpm;
}

const isTaken = (port, host) =>
  new Promise((resolve) => {
    const socket = connect({ port, host, timeout: 1000 });
    const done = (taken) => (socket.destroy(), resolve(taken));
    socket.on("connect", () => done(true)).on("timeout", () => done(false)).on("error", () => done(false));
  });

async function ownerOf(port) {
  const container = await ask("docker", "ps", "--filter", `publish=${port}`, "--format", '{{.Names}} {{.Label "com.docker.compose.project"}}');
  if (container) {
    const [name, project] = container.split("\n")[0].split(" ");
    return { project, text: `the container ${name}` };
  }
  const [, pid] = (await ask("lsof", "-nP", `-iTCP:${port}`, "-sTCP:LISTEN", "-Fp"))?.match(/^p(\d+)/m) ?? (await ask("ss", "-Hltnp", `sport = :${port}`))?.match(/pid=(\d+)/) ?? [];
  if (!pid) return { text: "another program" };
  const command = await ask("ps", "-o", "args=", "-p", pid);
  return { text: `process ${pid}${command ? ` (${command.slice(0, 90)})` : ""}` };
}

export async function checkPorts(names) {
  const problems = [];
  const seen = new Map();
  for (const name of names) {
    const port = PORTS[name];
    if (seen.has(port.number)) problems.push(`${port.name} and ${seen.get(port.number)} are both ${port.number}.`);
    seen.set(port.number, port.name);
    if (!(await isTaken(port.number, "127.0.0.1")) && !(await isTaken(port.number, "::1"))) continue;
    const owner = await ownerOf(port.number);
    if (owner.project === PROJECT) continue;
    problems.push(`Port ${bold(port.number)} for ${port.what} is taken by ${owner.text}. Stop it, or choose another port: ${port.name}=${port.number + 10000}`);
  }
  if (problems.length) throw new Explained(`${problems.join("\n")}\nPorts are set in ${relative(ROOT, ENV_FILE)}, one per line.`);
}
