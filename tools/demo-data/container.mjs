// Runs seed.mjs in a container of deploy/compose/compose.yaml.
import { once } from "node:events";
import { Worker } from "node:worker_threads";
import { eventually } from "./api.mjs";

await once(new Worker(new URL("forward.mjs", import.meta.url)), "message");

const answers = (url) => fetch(url, { signal: AbortSignal.timeout(5000) }).then(({ ok }) => ok, () => false);

console.log("Waiting until MEITREX has started ...");
if (!(await eventually(300, () => answers("http://core:8081/actuator/health/readiness")))) {
  console.error("The core does not start. Its log: docker compose -f deploy/compose/compose.yaml logs core");
  process.exit(1);
}

console.log("Loading the demo data ...");
await import("./seed.mjs");
if (process.exitCode) {
  console.error("The demo data is incomplete. Try again: ./demo seed");
  process.exit();
}
console.log(`
  Open      http://localhost:${process.env.FRONTEND_PORT}
  Password  meitrex-demo   for all users

  lecturer  owns the three example courses
  student1  student with much progress
  student2  student with less
  tutor     tutor in two of the courses
  admin     administrator of the platform

  ./demo stop   stops everything, ./demo reset also deletes the data
`);
process.exit();
