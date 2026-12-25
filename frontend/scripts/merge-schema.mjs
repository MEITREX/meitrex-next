// Builds src/schema.graphql, which relay-compiler reads, from the schema files
// of the backend modules:
//
//   pnpm merge-schema             update src/schema.graphql
//   pnpm merge-schema --check     fail if src/schema.graphql is out of date
//   pnpm merge-schema --dir <dir> read the schema files from another directory
import { readFile, readdir, writeFile } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { parseArgs } from "node:util";
import {
  Source,
  buildASTSchema,
  concatAST,
  lexicographicSortSchema,
  parse,
  printSchema,
  validateSchema,
} from "graphql";

const frontendDir = path.resolve(
  path.dirname(fileURLToPath(import.meta.url)),
  "..",
);
const target = path.join(frontendDir, "src/schema.graphql");

async function main() {
  const { values } = parseArgs({
    options: {
      check: { type: "boolean", default: false },
      dir: {
        type: "string",
        default: path.join(
          frontendDir,
          "../backend/schema/src/main/resources/graphql",
        ),
      },
    },
  });

  const files = (await readdir(values.dir, { recursive: true }))
    .filter((file) => file.endsWith(".graphqls"))
    .sort();
  if (files.length === 0) {
    throw new Error(`No .graphqls files found in ${values.dir}`);
  }

  const documents = await Promise.all(
    files.map(async (file) =>
      parse(
        new Source(await readFile(path.join(values.dir, file), "utf8"), file),
      ),
    ),
  );

  // Handles types that are defined in one file and extended in others.
  const schema = buildASTSchema(concatAST(documents));
  const errors = validateSchema(schema);
  if (errors.length > 0) {
    throw new Error(errors.map((error) => error.toString()).join("\n\n"));
  }

  const merged = printSchema(lexicographicSortSchema(schema)) + "\n";
  if (values.check) {
    if (merged !== (await readFile(target, "utf8"))) {
      throw new Error(
        "src/schema.graphql is out of date, run `pnpm merge-schema`",
      );
    }
    return;
  }
  await writeFile(target, merged);
  console.log(
    `Merged ${files.length} files into ${path.relative(process.cwd(), target)}`,
  );
}

main().catch((error) => {
  console.error(error instanceof Error ? error.message : error);
  process.exitCode = 1;
});
