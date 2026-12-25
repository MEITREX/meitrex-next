// Installs the version of pnpm named in "packageManager" into the image. It has
// to match the checksum that pnpm itself has written into pnpm-lock.yaml.
import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { readFileSync, rmSync } from "node:fs";

const { packageManager } = JSON.parse(readFileSync("package.json", "utf8"));
const version = /^pnpm@([\w.-]+)/.exec(packageManager)[1];
const name = `@pnpm/exe.linux-${process.arch}-musl@${version}`;

const [, entry] = readFileSync("pnpm-lock.yaml", "utf8").split(`'${name}':\n`);
const expected = /^ +resolution: \{integrity: (sha512-[\w+/=]+)/.exec(
  entry,
)?.[1];
if (!expected) {
  throw new Error(
    `pnpm-lock.yaml has no checksum of ${name}. Run pnpm install.`,
  );
}

const file = execFileSync("npm", ["pack", "--silent", name], {
  encoding: "utf8",
}).trim();
const actual = `sha512-${createHash("sha512").update(readFileSync(file)).digest("base64")}`;
if (actual !== expected) {
  throw new Error(`${name} has the checksum ${actual}, not ${expected}.`);
}
execFileSync("tar", [
  "-xzf",
  file,
  "-C",
  "/usr/local/bin",
  "--strip-components=1",
  "package/pnpm",
]);
rmSync(file);
