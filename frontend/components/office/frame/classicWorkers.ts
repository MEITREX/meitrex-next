/**
 * Lets the library start its parsers in the sandbox.
 *
 * It starts them as module workers from a blob: URL, which Chromium refuses in
 * a page with an opaque origin. Their code is plain script except for a first
 * line that tidies up the URL, so that line and the type are left out here. This
 * happens at run time and not in the bundler, so it works the same way in
 * development. Must run before the library is loaded.
 *
 * The idea is from "note" by Niklas Krieger and Steffen Becker (MIT).
 */
const FIRST_LINE = "URL.revokeObjectURL(import.meta.url);";

const NativeBlob = globalThis.Blob;
const NativeWorker = globalThis.Worker;
const workerScripts = new WeakSet<Blob>();
const classicUrls = new Set<string>();

globalThis.Blob = class extends NativeBlob {
  constructor(parts: BlobPart[] = [], options?: BlobPropertyBag) {
    const isWorker = parts[0] === FIRST_LINE;
    super(isWorker ? parts.slice(1) : parts, options);
    if (isWorker) workerScripts.add(this);
  }
};

const createObjectURL = URL.createObjectURL.bind(URL);
URL.createObjectURL = (object) => {
  const url = createObjectURL(object);
  if (object instanceof NativeBlob && workerScripts.has(object))
    classicUrls.add(url);
  return url;
};

globalThis.Worker = class extends NativeWorker {
  constructor(url: string | URL, options?: WorkerOptions) {
    const classic = classicUrls.has(String(url));
    super(url, classic ? { ...options, type: "classic" } : options);
  }
};

export {};
