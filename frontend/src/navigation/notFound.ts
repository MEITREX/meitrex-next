/** Shows the "not found" page in place of the current one. */
export class NotFoundError extends Error {
  override name = "NotFoundError";
}

/** Call while rendering when the address names something that can't exist. */
export function notFound(): never {
  throw new NotFoundError("This page does not exist.");
}
