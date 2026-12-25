import { createClient } from "graphql-ws";
import {
  Environment,
  FetchFunction,
  Network,
  Observable,
  RecordSource,
  Store,
  SubscribeFunction,
} from "relay-runtime";
import { dispatch } from "./bus";
import { getConfig, getGraphqlWsUrl } from "./config";
import { connectionError, type ServerError } from "./request";

/** Returns a valid access token; renews it when it has expired. */
export type GetToken = () => Promise<string | undefined>;

/** Code of an error, and reason why the server closes a WebSocket. */
const ACCOUNT_DELETED = "ACCOUNT_DELETED";

const MAX_RECONNECT_WAIT_MS = 30_000;

const reconnectListeners = new Set<() => void>();

/**
 * Calls the listener when the subscriptions run again after the connection was
 * lost, which also happens whenever a token expires. Events in between are not
 * sent again, so refetch what may have changed. Returns the unsubscribe
 * function.
 */
export function onReconnect(listener: () => void) {
  reconnectListeners.add(listener);
  return () => {
    reconnectListeners.delete(listener);
  };
}

/** Creates the environment; one is enough for the whole browser session. */
export function createRelayEnvironment(getToken: GetToken) {
  return new Environment({
    network: Network.create(
      createFetchFn(getToken),
      createSubscribeFn(getToken),
    ),
    store: new Store(new RecordSource()),
    // The server knows a user under the same id as UserInfo and PublicUserInfo.
    getDataID: ({ id }, typeName) =>
      typeName === "PublicUserInfo" && id ? `public:${id}` : id,
  });
}

function createFetchFn(getToken: GetToken): FetchFunction {
  return async (request, variables) => {
    const token = await getToken();
    const response = await send(getConfig().graphqlUrl, {
      method: "POST",
      headers: {
        Accept:
          "application/graphql-response+json; charset=utf-8, application/json; charset=utf-8",
        "Content-Type": "application/json",
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: JSON.stringify({ query: request.text, variables }),
    });
    noticeDeletion(response?.errors);
    return response;
  };
}

/** Any request can say that the account was deleted; pages need not care. */
function noticeDeletion(errors: unknown) {
  if (!Array.isArray(errors)) return;
  const isDeleted = (errors as ServerError[]).some(
    ({ extensions }) => extensions?.code === ACCOUNT_DELETED,
  );
  if (isDeleted) dispatch({ type: "accountDeleted" });
}

/** The answer of the server; a page of a proxy in front of it is none. */
async function send(url: string, init: RequestInit) {
  try {
    const response = await fetch(url, init);
    return await response.json();
  } catch {
    throw connectionError();
  }
}

function createSubscribeFn(getToken: GetToken): SubscribeFunction {
  const client = createClient({
    url: getGraphqlWsUrl(),
    // Asked again for every connection: the server closes the socket with 4403
    // when the token expires, and the client then reconnects with a new one.
    connectionParams: async () => {
      const token = await getToken();
      return token ? { Authorization: `Bearer ${token}` } : {};
    },
    // The computer may sleep for hours, so never give up.
    retryAttempts: Infinity,
    retryWait: (retries) =>
      new Promise((resolve) =>
        setTimeout(
          resolve,
          Math.min(1_000 * 2 ** retries, MAX_RECONNECT_WAIT_MS) +
            Math.random() * 1_000,
        ),
      ),
    on: {
      connected: (_socket, _payload, wasRetry) => {
        if (wasRetry) reconnectListeners.forEach((listener) => listener());
      },
      // Pages that are open without sending requests learn of it here.
      closed: (event) => {
        if ((event as CloseEvent).reason === ACCOUNT_DELETED) {
          dispatch({ type: "accountDeleted" });
        }
      },
    },
  });

  return (operation, variables) =>
    Observable.create((sink) =>
      client.subscribe(
        { query: operation.text ?? "", variables },
        {
          // graphql-ws and Relay type the same payload differently
          next: (data) => {
            noticeDeletion(data.errors);
            sink.next(data as Parameters<typeof sink.next>[0]);
          },
          error: (error) => {
            noticeDeletion(error);
            sink.error(toError(error));
          },
          complete: () => sink.complete(),
        },
      ),
    );
}

function toError(error: unknown): Error {
  if (error instanceof Error) return error;
  if (error instanceof CloseEvent) {
    return new Error(
      `WebSocket closed: code=${error.code} reason=${error.reason || "(none)"}`,
    );
  }
  return new Error(typeof error === "string" ? error : JSON.stringify(error));
}
