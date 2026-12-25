// Programs that ./dev starts: complete output into a log file, the interesting lines onto the screen.
import { execFile, spawn } from "node:child_process";
import { createWriteStream, mkdirSync } from "node:fs";
import { join, relative } from "node:path";
import { createInterface } from "node:readline";
import { LOGS, ROOT } from "./config.mjs";

const colours = process.stdout.isTTY && !process.env.NO_COLOR;
const paint = (code) => (text) => (colours ? `\x1b[${code}m${text}\x1b[0m` : text);
export const bold = paint(1);
export const red = paint(31);
const grey = paint(90);

/** A problem of the user's that is explained by its message alone. */
export class Explained extends Error {}

export const say = (part, text) => console.log(`${grey(part.padEnd(8))} ${text}`);
export const logFile = (part) => join(LOGS, `${part}.log`);
export const logName = (part) => relative(ROOT, logFile(part));

const running = new Set();
const PROBLEM = /\b(ERROR|WARN|FATAL)\b|\berror:|^e: |FAILED|^Caused by/i;

/** Leaves out time, process and thread of a Spring Boot log line; the log file has them. */
function shorten(line) {
  const text = line.replace(/^\S+\s+(ERROR|WARN)\s.*?\[[^\]]*\] (\S+)\s*: /, "$1 $2: ");
  return text.length > 400 ? `${text.slice(0, 400)} ...` : text;
}

/**
 * [show] picks the lines for the screen. Every program gets a process group of its own: Ctrl+C reaches only ./dev, which
 * then stops them in order.
 */
export function start(part, command, args, { env = {}, cwd = ROOT, show = (line) => PROBLEM.test(line), append = false } = {}) {
  mkdirSync(LOGS, { recursive: true });
  const log = createWriteStream(logFile(part), { flags: append ? "a" : "w" });
  const child = spawn(command, args, { cwd, env: { ...process.env, ...env }, detached: true, stdio: ["ignore", "pipe", "pipe"] });
  const program = { part, child, lines: [], stopping: false };
  running.add(program);
  for (const stream of [child.stdout, child.stderr]) {
    createInterface({ input: stream }).on("line", (line) => {
      log.write(`${line}\n`);
      program.lines.push(line);
      if (program.lines.length > 400) program.lines.shift();
      if (!program.stopping && show(line.replace(/\x1b\[[0-9;]*m/g, ""))) say(part, shorten(line));
    });
  }
  program.exit = new Promise((resolve) => {
    child.on("error", (error) => {
      program.lines.push(error.message);
      resolve(-1);
    });
    child.on("close", (code) => resolve(code ?? -1));
  }).then((code) => {
    running.delete(program);
    log.end();
    return code;
  });
  return program;
}

/** For programs that should run until ./dev ends. */
export function startForGood(part, ...rest) {
  const program = start(part, ...rest);
  program.exit.then(() => program.stopping || say(part, red(`Has ended, see ${logName(part)}`)));
  return program;
}

/** Runs a program to its end. [what] it does, for the message if it fails. */
export async function run(part, what, command, args, options) {
  const program = start(part, command, args, options);
  if ((await program.exit) !== 0) throw new Explained(`${what} has failed. The end of ${logName(part)}:\n${program.lines.slice(-8).map((line) => `  ${line}`).join("\n")}`);
}

/** Asks nicely, and after ten seconds no longer. */
export async function stop(program) {
  if (!program || !running.has(program)) return;
  program.stopping = true;
  const signal = (name) => {
    try {
      process.kill(-program.child.pid, name);
    } catch {
      // it ended in the meantime
    }
  };
  signal("SIGTERM");
  const force = setTimeout(() => signal("SIGKILL"), 10_000);
  await program.exit;
  clearTimeout(force);
}

export const stopAll = () => Promise.all([...running].map(stop));

/** Output of a short command, or undefined if it fails or does not exist. */
export const ask = (command, ...args) =>
  new Promise((resolve) => execFile(command, args, { cwd: ROOT }, (error, stdout, stderr) => resolve(error ? undefined : (stdout || stderr).trim())));

export const pause = (milliseconds) => new Promise((resolve) => setTimeout(resolve, milliseconds));

/** Waits until an address answers with success. False if [alive] says that there is nothing to wait for. */
export async function answers(address, { seconds = 180, alive = () => true } = {}) {
  for (const end = Date.now() + seconds * 1000; Date.now() < end && alive(); await pause(300)) {
    const response = await fetch(address, { signal: AbortSignal.timeout(3000) }).catch(() => undefined);
    if (response?.ok) return true;
  }
  return false;
}

export const isRunning = (program) => running.has(program);
