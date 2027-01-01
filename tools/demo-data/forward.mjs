// Addresses for uploads and for Git name localhost, as browsers need them. In the container of the demo data that is the
// container itself, so this passes them on. In a thread of its own, because seed.mjs blocks while Git runs.
import { connect, createServer } from "node:net";
import { parentPort } from "node:worker_threads";

const { CORE_PORT, KEYCLOAK_PORT, STORAGE_PORT } = process.env;

for (const [port, host, target] of [[CORE_PORT, "core", 8080], [KEYCLOAK_PORT, "keycloak", 8080], [STORAGE_PORT, "rustfs", 9000]]) {
  const server = createServer((client) => {
    const service = connect(target, host);
    client.on("error", () => service.destroy());
    service.on("error", () => client.destroy());
    client.pipe(service).pipe(client);
  });
  await new Promise((resolve, reject) => server.once("error", reject).listen(Number(port), resolve));
}
parentPort.postMessage("ready");
