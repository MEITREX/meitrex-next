// The core and the build agent: built by Gradle, started without it.
import { cpSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { basename, join } from "node:path";
import { ROOT, WORK } from "./config.mjs";
import { start, startForGood } from "./processes.mjs";

const BACKEND = join(ROOT, "backend");
const LAUNCH = join(WORK, "launch");
const MAIN = {
  app: "de.unistuttgart.iste.meitrex.MeitrexApplicationKt",
  "build-agent": "de.unistuttgart.iste.meitrex.buildagent.BuildAgentApplicationKt",
};

/** Compiles the projects. True if that worked; compiler errors appear on the screen. */
export async function build(projects) {
  const args = ["--init-script", join(import.meta.dirname, "launch.init.gradle.kts"), "--console=plain", "--quiet", ...projects.map((project) => `:${project}:describeLaunch`)];
  const show = (line) => /^e: |^> /.test(line) && !/^> (Run with|Get more help|A failure occurred)/.test(line);
  return (await start("build", join(BACKEND, "gradlew"), args, { cwd: BACKEND, env: { MEITREX_DEV_LAUNCH: LAUNCH }, show }).exit) === 0;
}

/**
 * Starts what was built last. The classes of this repository are copied first, so that a running program does not lose
 * them while Gradle builds the next version.
 */
export function launch(part, project, { env, options = [], show }) {
  const [java, ...classpath] = readFileSync(join(LAUNCH, `${project}.txt`), "utf8").split("\n");
  const copies = join(LAUNCH, project);
  rmSync(copies, { recursive: true, force: true });
  mkdirSync(copies, { recursive: true });
  const entries = classpath.map((entry, index) => {
    if (!entry.startsWith(BACKEND)) return entry;
    const copy = join(copies, `${index}-${basename(entry)}`);
    cpSync(entry, copy, { recursive: true });
    return copy;
  });
  const file = join(LAUNCH, `${project}.args`);
  writeFileSync(file, `-cp "${entries.join(":")}"\n`);
  return startForGood(part, java, ["-XX:TieredStopAtLevel=1", "-Xmx1g", "--enable-native-access=ALL-UNNAMED", ...options, `@${file}`, MAIN[project]], { env, show, cwd: WORK });
}
