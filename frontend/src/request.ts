/**
 * Sending requests and telling the user what went wrong, the same way on every
 * page.
 */
import { useCallback } from "react";
import { type GraphQLTaggedNode, useMutation } from "react-relay";
import {
  getRequest,
  type GraphQLResponse,
  type IEnvironment,
  type MutationParameters,
  type Observable,
  type OperationType,
  type SelectorStoreUpdater,
} from "relay-runtime";

export type ServerError = {
  message: string;
  extensions?: { code?: string; exception?: string } | null;
};

/** Plain words where the text of the server alone does not say what to do. */
const TEXTS: Record<string, string> = {
  NO_ACCESS: "You don't have the rights for this.",
  NOT_AVAILABLE:
    "This content is still locked. Finish the contents before it, or wait until its chapter starts.",
  NOT_READY: "This is still being prepared. Please try again later.",
  DEADLINE_PASSED: "The due date has passed, so nothing can be changed.",
  RESPONSE_TOO_LARGE: "This is too much to load at once.",
  AI_DISABLED: "This AI function is switched off here.",
  ACCOUNT_DELETED: "This account has been deleted.",
  LAST_SUPER_USER:
    "Administrators of the installation can only be deleted by another one, so that one always remains.",
  UPLOAD_NOT_FOUND: "The file did not arrive. Please upload it again.",
  UPLOAD_ADDRESS_USED: "The upload has expired. Please upload the file again.",
};

const NO_CONNECTION =
  "The server could not be reached. Check your connection and try again.";

/**
 * What the server has answered. Relay throws an error with a `source` only if
 * there was an answer, so without a connection the list is empty.
 */
export function serverErrors(error: unknown): readonly ServerError[] {
  const { source } = (error ?? {}) as {
    source?: { errors?: readonly ServerError[] | null };
  };
  return source?.errors ?? [];
}

export function hasErrorCode(error: unknown, code: string) {
  if (error instanceof RequestError) return error.code === code;
  return serverErrors(error).some(
    ({ extensions }) => extensions?.code === code,
  );
}

/**
 * A failed request, with a text for the user. Code that throws its own errors
 * uses it too, so that the text can be shown the same way.
 */
export class RequestError extends Error {
  constructor(
    message: string,
    /** The code of the server, or undefined if the error is not from there. */
    readonly code?: string,
    /** The server did not answer, so nobody knows what it has done. */
    readonly isConnectionProblem = false,
  ) {
    super(message);
    this.name = "RequestError";
  }
}

export const connectionError = () =>
  new RequestError(NO_CONNECTION, undefined, true);

export function toRequestError(error: unknown): RequestError {
  if (error instanceof RequestError) return error;
  return fromServer(serverErrors(error)) ?? connectionError();
}

function fromServer(errors: Parameters<typeof firstError>[0]) {
  const text = firstError(errors);
  if (text === undefined) return undefined;
  const [{ extensions }] = errors as readonly ServerError[];
  return new RequestError(text, extensions?.code ?? undefined);
}

/** What to tell the user about a request that has failed. */
export function errorText(error: unknown): string {
  return toRequestError(error).message;
}

/**
 * The same for the errors that `onCompleted` gets next to some data. Nothing
 * if there are none.
 */
export function firstError(
  errors: readonly { message: string }[] | null | undefined,
): string | undefined {
  const error = errors?.[0] as ServerError | undefined;
  if (!error) return undefined;

  const { message, extensions } = error;
  if (extensions?.code && Object.hasOwn(TEXTS, extensions.code)) {
    return TEXTS[extensions.code];
  }
  // Some of these messages contain technical ids.
  if (
    extensions?.code === "NOT_FOUND" &&
    /[0-9a-f]{8}-[0-9a-f]{4}/.test(message)
  ) {
    return "This does not exist any more. Reload the page.";
  }
  return message;
}

/**
 * Like Relay's `useMutation`, but as a promise. It also fails if the server
 * reports an error next to some data, as it does for nullable fields.
 */
export function useRequest<T extends MutationParameters>(
  mutation: GraphQLTaggedNode,
) {
  const [commit, isRunning] = useMutation<T>(mutation);

  const run = useCallback(
    (
      variables: T["variables"],
      updater?: SelectorStoreUpdater<T["response"]>,
    ) =>
      new Promise<T["response"]>((resolve, reject) => {
        commit({
          variables,
          updater,
          onCompleted: (response, errors) => {
            const problem = fromServer(errors);
            if (problem) reject(problem);
            else resolve(response);
          },
          onError: (error) => reject(toRequestError(error)),
        });
      }),
    [commit],
  );

  return [run, isRunning] as const;
}

/**
 * Sends any operation past Relay's store and returns what the server answers,
 * for answers that are secret, or needed only once.
 * Fragments in it need `@relay(mask: false)`.
 */
export function execute<T extends OperationType>(
  environment: IEnvironment,
  operation: GraphQLTaggedNode,
  variables: T["variables"],
): Observable<T["response"]> {
  return environment
    .getNetwork()
    .execute(getRequest(operation).params, variables, { force: true })
    .map((answer: GraphQLResponse) => {
      const { data, errors } = (Array.isArray(answer) ? answer[0] : answer) as {
        data?: T["response"] | null;
        errors?: ServerError[];
      };
      const problem = fromServer(errors);
      if (problem) throw problem;
      if (!data) throw new RequestError("The server sent no answer.");
      return data;
    });
}

/** The answer of a query or mutation sent with `execute`. */
export async function executeOnce<T extends OperationType>(
  ...args: Parameters<typeof execute<T>>
): Promise<T["response"]> {
  try {
    const answer = await execute<T>(...args).toPromise();
    if (!answer) throw new RequestError("The server sent no answer.");
    return answer;
  } catch (error) {
    throw toRequestError(error);
  }
}
