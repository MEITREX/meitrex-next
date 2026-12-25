// Checks that src/routes.tsx has every page and layout of the app folder, at the
// address that its folder is named after.
import { globSync, readFileSync } from "node:fs";
import path from "node:path";

const root = path.join(import.meta.dirname, "..");
const read = (file) => readFileSync(path.join(root, file), "utf8");
const routes = read("src/routes.tsx");

const files = globSync("app/**/{page,layout}.tsx", { cwd: root }).map((file) =>
  file.replaceAll(path.sep, "/"),
);
const missing = files.filter(
  (file) => !routes.includes(`"@/${file.replace(/\.tsx$/, "")}"`),
);

// "app/courses/[courseId]/page" is shown at "courses/:courseId". Addresses in
// the routes are relative to the parent, so only the end has to match.
const misplaced = [
  ...routes.matchAll(
    /path: "([^"]+)",\s*\.\.\.page\(\s*\(\) =>\s*import\(\s*"@\/app\/([^"]+)\/page"/g,
  ),
].filter(([, address, folder]) => {
  const expected = folder
    .replaceAll(/\([^)]*\)\//g, "")
    .replaceAll(/\[(\w+)\]/g, ":$1");
  return !`/${expected}`.endsWith(`/${address}`);
});

for (const file of missing) console.error(`No route shows ${file}`);
for (const [, address, folder] of misplaced)
  console.error(`The address "${address}" shows the page of ${folder}`);
if (missing.length || misplaced.length) process.exit(1);
console.log(`All ${files.length} pages and layouts have a route.`);
