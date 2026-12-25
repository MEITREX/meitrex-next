import type {
  NotificationHandler,
  Disposable,
} from "vscode-languageserver-protocol/browser";
import { MonacoLanguageClient } from "monaco-languageclient";
import {
  BrowserMessageReader,
  BrowserMessageWriter,
  createProtocolConnection,
} from "vscode-languageserver-protocol/browser";
import { LogLevel } from "@codingame/monaco-vscode-api";
import { useWorkerFactory } from "monaco-languageclient/workerFactory";
import * as monaco from "monaco-editor";
import {
  customDarkTheme,
  customLightTheme,
  languageConfiguration,
  monarchTokenProvider,
} from "@hylimo/monaco-editor-support";
import { CloseAction, ErrorAction } from "vscode-languageclient";
import {
  ConfigNotification,
  UpdateEditorConfigNotification,
  RemoteNotification,
  RemoteRequest,
  SetLanguageServerIdNotification,
} from "@hylimo/diagram-protocol";
import {
  getEnhancedMonacoEnvironment,
  MonacoVscodeApiWrapper,
  type MonacoVscodeApiConfig,
} from "monaco-languageclient/vscodeApiWrapper";

export const defaultDiagramConfig = {
  theme: "light",
  primaryColor: "#000000",
  backgroundColor: "#ffffff",
  enableFontSubsetting: true,
  enableExternalFonts: false,
};

export const defaultEditorConfig = {
  toolboxEnabled: true,
  snappingEnabled: true,
  gridEnabled: true,
};

/**
 * The language identifier for the SyncScript language.
 */
export const language = "syncscript";

/**
 * Sets up the language client for the SyncScript language.
 *
 * @returns a promise that resolves to a proxy for the language client
 */
export async function setupLanguageClient() {
  // Messages are always addressed by method name instead of by their `type`
  // object: the HyLiMo packages are built against an older version of
  // vscode-jsonrpc than monaco-languageclient, and jsonrpc rejects type objects
  // that were created by another copy of the library.
  const [worker, secondaryWorker] = [0, 1].map(
    () =>
      new Worker(new URL("./languageServer.ts", import.meta.url), {
        type: "module",
      }),
  );
  const secondaryConnection = createProtocolConnection(
    new BrowserMessageReader(secondaryWorker),
    new BrowserMessageWriter(secondaryWorker),
  );
  secondaryConnection.listen();

  const reader = new BrowserMessageReader(worker);
  const writer = new BrowserMessageWriter(worker);

  const vscodeApiConfig: MonacoVscodeApiConfig = {
    $type: "classic",
    viewsConfig: {
      $type: "EditorService",
    },
    logLevel: LogLevel.Warning,
    monacoWorkerFactory: () => {
      const envEnhanced = getEnhancedMonacoEnvironment();
      envEnhanced.getWorker = (workerId, label) => {
        if (label === "editorWorkerService") {
          return new Worker(
            new URL(
              "@codingame/monaco-vscode-editor-api/esm/vs/editor/editor.worker.js",
              import.meta.url,
            ),
            { type: "module" },
          );
        } else {
          throw new Error(`Unknown worker label: ${label}`);
        }
      };
    },
  };

  const vscodeApi = new MonacoVscodeApiWrapper(vscodeApiConfig);
  await vscodeApi.start();

  monaco.languages.register({ id: language });
  monaco.languages.setLanguageConfiguration(language, languageConfiguration);
  monaco.languages.setMonarchTokensProvider(language, monarchTokenProvider);
  monaco.editor.defineTheme("custom-light", customLightTheme);
  monaco.editor.setTheme("custom-light");

  const client = new MonacoLanguageClient({
    name: "SyncScript Language Client",
    clientOptions: {
      documentSelector: [{ language }],
      errorHandler: {
        error: () => ({ action: ErrorAction.Continue }),
        closed: () => ({ action: CloseAction.DoNotRestart }),
      },
    },
    messageTransports: { reader, writer },
  });
  await client.start();

  client.onNotification(RemoteNotification.type.method, (message) => {
    secondaryConnection.sendNotification(
      RemoteNotification.type.method,
      message,
    );
  });
  secondaryConnection.onNotification(
    RemoteNotification.type.method,
    (message) => {
      client.sendNotification(RemoteNotification.type.method, message);
    },
  );
  client.onRequest(RemoteRequest.type.method, async (request) => {
    return secondaryConnection.sendRequest(RemoteRequest.type.method, request);
  });
  secondaryConnection.onRequest(RemoteRequest.type.method, (request) => {
    return client.sendRequest(RemoteRequest.type.method, request);
  });
  await secondaryConnection.sendNotification(
    SetLanguageServerIdNotification.type.method,
    1,
  );

  await client.sendNotification(ConfigNotification.type.method, {
    diagramConfig: defaultDiagramConfig,
    editorConfig: defaultEditorConfig,
    settings: {},
  });

  return new LanguageClientProxy(client);
}

/** Structural version of jsonrpc's NotificationType, valid across versions. */
type NotificationType<P> = {
  readonly method: string;
  readonly _: [P, unknown] | undefined;
};

/**
 * A proxy for the language client that allows for multiple subscriptions to the same notification type.
 */
export class LanguageClientProxy {
  /**
   * A map of notification handlers for each method.
   */
  private readonly handlers: Map<string, Set<NotificationHandler<any>>> =
    new Map();

  /**
   * Creates a new LanguageClientProxy with the given client.
   * @param client the language client to proxy to
   */
  constructor(private readonly client: MonacoLanguageClient) {}

  /**
   * @see MonacoLanguageClient.onNotification
   */
  onNotification<P>(
    type: NotificationType<P>,
    handler: NotificationHandler<P>,
  ): Disposable {
    if (!this.handlers.has(type.method)) {
      this.handlers.set(type.method, new Set());
      this.client.onNotification(type.method, (params) => {
        this.handlers.get(type.method)?.forEach((handler) => handler(params));
      });
    }
    this.handlers.get(type.method)?.add(handler);
    return {
      dispose: () => {
        this.handlers.get(type.method)?.delete(handler);
      },
    };
  }

  /**
   * @see MonacoLanguageClient.sendNotification
   */
  sendNotification<P>(type: NotificationType<P>, params?: P): Promise<void> {
    return this.client.sendNotification(type.method, params);
  }
}
