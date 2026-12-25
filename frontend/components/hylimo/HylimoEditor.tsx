import {
  language,
  LanguageClientProxy,
  setupLanguageClient,
} from "@/components/hylimo/lspPlugin";
import type { Root } from "@hylimo/diagram-common";
import {
  DiagramActionNotification,
  DiagramCloseNotification,
  DiagramOpenNotification,
} from "@hylimo/diagram-protocol";
import { createContainer, DiagramServerProxy, TYPES } from "@hylimo/diagram-ui";
import { Box } from "@mui/material";
import {
  EditorApp,
  type EditorAppConfig,
} from "monaco-languageclient/editorApp";
import { useEffect, useRef, useState } from "react";
import { Group, Panel, Separator } from "react-resizable-panels";
import {
  type ActionHandlerRegistry,
  type IActionDispatcher,
  type IActionHandler,
  InitializeCanvasBoundsAction,
} from "sprotty";
import { FitToScreenAction, RequestModelAction } from "sprotty-protocol";
import type { Disposable } from "vscode-languageserver-protocol";
import { DiagramDownload } from "./DiagramDownload";

import "@hylimo/diagram-ui/css/hylimo.css";
import "@hylimo/diagram-ui/css/toolbox.css";
import "./style.css";

enum TransactionState {
  None,
  InProgress,
  Committed,
}

let globalLanguageClientPromise: Promise<LanguageClientProxy> | null = null;
function getLanguageClient() {
  if (!globalLanguageClientPromise) {
    globalLanguageClientPromise = setupLanguageClient();
  }
  return globalLanguageClientPromise;
}

export default function HylimoEditor({
  initialValue,
  onChange,
  readOnly = false,
}: {
  initialValue: string;
  onChange(value: string): void;
  readOnly?: boolean;
}) {
  const [diagram, setDiagram] = useState<Root | undefined>();
  const editorElement = useRef<HTMLDivElement | null>(null);
  const sprottyWrapperRef = useRef<HTMLDivElement | null>(null);
  const disposablesRef = useRef<Disposable[]>([]);
  const languageClientRef = useRef<Promise<LanguageClientProxy> | null>(null);
  const editorStartedRef = useRef(false);
  type MonacoEditor = NonNullable<ReturnType<EditorApp["getEditor"]>>;

  const monacoEditorRef = useRef<MonacoEditor | null>(null);
  const readOnlyRef = useRef(readOnly);
  const isUpdatingModelRef = useRef(false);
  const fitRef = useRef<((delay: number) => void) | null>(null);
  const modelUriRef = useRef(
    `file:///diagram-${Math.random().toString(36).slice(2)}.hyl`,
  );
  const sprottyContainerIdRef = useRef(
    `sprotty-container-${Math.random().toString(36).slice(2)}`,
  );
  const fitTimeoutRef = useRef<number | null>(null);

  // The editor is set up once, so it reads what can change later from here.
  const latestRef = useRef({ initialValue, onChange });
  useEffect(() => {
    latestRef.current = { initialValue, onChange };
  }, [initialValue, onChange]);

  // 1. Sync and Update
  useEffect(() => {
    readOnlyRef.current = readOnly;
    const editor = monacoEditorRef.current;

    if (editor) {
      editor.updateOptions({
        readOnly: readOnly,
        domReadOnly: readOnly,
      });

      const currentModel = editor.getModel();
      if (currentModel && currentModel.getValue() !== initialValue) {
        isUpdatingModelRef.current = true;
        currentModel.setValue(initialValue);
        isUpdatingModelRef.current = false;

        fitRef.current?.(250);
      }
    }
  }, [readOnly, initialValue]);

  // 2. Init
  useEffect(() => {
    let resizeObserver: ResizeObserver | null = null;
    let isDisposed = false;

    (async () => {
      // Keep the element: React detaches the ref while the page is suspended.
      const container = editorElement.current;
      const sprottyWrapper = sprottyWrapperRef.current;
      if (!container || editorStartedRef.current) return;
      editorStartedRef.current = true;

      if (!languageClientRef.current) {
        languageClientRef.current = getLanguageClient();
      }
      const currentLanguageClient = await languageClientRef.current;
      if (isDisposed) return;

      const editorAppConfig: EditorAppConfig = {
        editorOptions: {
          language,
          readOnly: readOnlyRef.current,
          domReadOnly: readOnlyRef.current,
          fixedOverflowWidgets: true,
          glyphMargin: false,
          minimap: { enabled: false },
          editContext: false,
        },
        codeResources: {
          modified: {
            text: latestRef.current.initialValue,
            uri: modelUriRef.current,
            enforceLanguageId: language,
          },
        },
        overrideAutomaticLayout: false,
      };

      const editorApp = new EditorApp(editorAppConfig);
      disposablesRef.current.push(editorApp);
      await editorApp.start(container);
      if (isDisposed) return;

      const monacoEditor = editorApp.getEditor()!;
      monacoEditorRef.current = monacoEditor;

      const editorModel = monacoEditor.getModel()!;
      // both can change while the editor starts
      monacoEditor.updateOptions({
        readOnly: readOnlyRef.current,
        domReadOnly: readOnlyRef.current,
      });
      if (editorModel.getValue() !== latestRef.current.initialValue) {
        editorModel.setValue(latestRef.current.initialValue);
      }
      const transactionStatus = { state: TransactionState.None };

      const originalPushStackElement =
        editorModel.pushStackElement.bind(editorModel);

      editorModel.pushStackElement = () => {
        if (transactionStatus.state === TransactionState.None) {
          originalPushStackElement();
        }
      };

      const keyDownDisposable = monacoEditor.onKeyDown((e) => {
        if (readOnlyRef.current) {
          const isCopy = (e.ctrlKey || e.metaKey) && e.keyCode === 33;
          const isNavKey = [1, 2, 15, 16, 17, 18, 19, 20].includes(e.keyCode);
          if (!isCopy && !isNavKey) {
            e.preventDefault();
            e.stopPropagation();
          }
        }
      });
      disposablesRef.current.push(keyDownDisposable);

      const changeDisposable = monacoEditor.onDidChangeModelContent(() => {
        if (!readOnlyRef.current && !isUpdatingModelRef.current) {
          const newValue = monacoEditor.getValue();
          latestRef.current.onChange(newValue);

          if (transactionStatus.state === TransactionState.Committed) {
            transactionStatus.state = TransactionState.None;
          }
        }
      });
      disposablesRef.current.push(changeDisposable);

      const uri =
        monacoEditor.getModel()?.uri?.toString() ?? modelUriRef.current;
      if (!uri) return;

      await currentLanguageClient.sendNotification(
        DiagramOpenNotification.type,
        {
          clientId: uri,
          diagramUri: uri,
        },
      );

      class LspDiagramServerProxy extends DiagramServerProxy {
        clientId = uri!;
        initialize(registry: ActionHandlerRegistry): void {
          super.initialize(registry);
          registry.register("toolboxEditPredictionResponseAction", {
            handle: () => {},
          } as IActionHandler);
          const notificationDisposable = currentLanguageClient.onNotification(
            DiagramActionNotification.type,
            (msg: any) => {
              // Extract diagram from action if available (similar to Hylimo Vue version)
              if (
                msg.action?.newRoot !== undefined &&
                msg.clientId === this.clientId
              ) {
                setDiagram(msg.action.newRoot as Root);
              }
              if (msg.clientId === this.clientId) this.messageReceived(msg);
            },
          );
          disposablesRef.current.push(notificationDisposable);
        }
        protected sendMessage(msg: any): void {
          const actionKind = msg.action?.kind || msg.kind;
          const essential = [
            "requestModel",
            "computedBounds",
            "fitToScreen",
            "center",
            "setViewport",
          ];
          if (!readOnlyRef.current || essential.includes(actionKind)) {
            msg.clientId = this.clientId;
            currentLanguageClient.sendNotification(
              DiagramActionNotification.type,
              msg,
            );
          }
        }
        protected handleUndo(): void {
          monacoEditor.focus();
          monacoEditor.trigger("diagram", "undo", {});
        }

        protected handleRedo(): void {
          monacoEditor.focus();
          monacoEditor.trigger("diagram", "redo", {});
        }

        protected handleTransactionStart(): void {
          originalPushStackElement();
          transactionStatus.state = TransactionState.InProgress;
        }

        protected handleTransactionCommit(): void {
          transactionStatus.state = TransactionState.Committed;
        }
      }

      const sprotty = createContainer(sprottyContainerIdRef.current);
      sprotty.bind(LspDiagramServerProxy).toSelf().inSingletonScope();
      sprotty.bind(TYPES.ModelSource).toService(LspDiagramServerProxy);

      const currentActionDispatcher = sprotty.get<IActionDispatcher>(
        TYPES.IActionDispatcher,
      );

      const scheduleFit = (delay = 120) => {
        if (fitTimeoutRef.current !== null) {
          window.clearTimeout(fitTimeoutRef.current);
        }
        fitTimeoutRef.current = window.setTimeout(() => {
          if (isDisposed) return;
          monacoEditor.layout();
          const box = sprottyWrapper?.getBoundingClientRect();
          // Without a size the position of the diagram becomes NaN for good.
          // The ResizeObserver calls again as soon as there is one.
          if (!box?.width || !box.height) return;
          // Sprotty measures itself only once, which can be too early.
          currentActionDispatcher.dispatch(
            InitializeCanvasBoundsAction.create({
              x: box.left + window.scrollX,
              y: box.top + window.scrollY,
              width: box.width,
              height: box.height,
            }),
          );
          currentActionDispatcher.dispatch(
            FitToScreenAction.create([], {
              padding: 50,
              maxZoom: 2,
              animate: false,
            }),
          );
        }, delay);
      };
      fitRef.current = scheduleFit;

      resizeObserver = new ResizeObserver(() => {
        monacoEditor.layout();
        scheduleFit(120);
      });

      resizeObserver.observe(container);
      if (sprottyWrapper) resizeObserver.observe(sprottyWrapper);

      currentActionDispatcher
        .request(RequestModelAction.create())
        .then((response: any) => {
          if (isDisposed) return;
          currentActionDispatcher.dispatch(response);
          requestAnimationFrame(() => scheduleFit(0));
          setTimeout(() => {
            if (isDisposed) return;
            scheduleFit(0);
          }, 200);
          setTimeout(() => {
            if (isDisposed) return;
            scheduleFit(0);
          }, 500);
        });
    })();

    return () => {
      isDisposed = true;
      const uri =
        monacoEditorRef.current?.getModel()?.uri?.toString() ??
        modelUriRef.current;
      const languageClientPromise = languageClientRef.current;
      if (languageClientPromise) {
        void languageClientPromise.then((client) => {
          client.sendNotification(DiagramCloseNotification.type, uri);
        });
      }
      if (fitTimeoutRef.current !== null) {
        window.clearTimeout(fitTimeoutRef.current);
        fitTimeoutRef.current = null;
      }
      disposablesRef.current.forEach((d) => d.dispose?.());
      disposablesRef.current = [];
      editorStartedRef.current = false;
      fitRef.current = null;
      monacoEditorRef.current = null;
      if (resizeObserver) resizeObserver.disconnect();
    };
  }, []);

  return (
    <Box
      sx={{
        height: "100%",
        width: "100%",
        overflow: "hidden",
        display: "flex",
        flexDirection: "column",
        "& .gutter": {
          backgroundColor: "action.hover",
          width: "10px",
          cursor: "col-resize",
        },
        "& .toolbox-wrapper, & .toolbox-root": {
          display: readOnly ? "none !important" : "block",
        },
        "& .selectable": {
          pointerEvents: readOnly ? "none !important" : "all",
        },
        "& .readonly-mode .monaco-editor .view-lines": {
          userSelect: "text !important",
          cursor: "not-allowed !important",
        },
      }}
    >
      <Box
        sx={{
          p: 1,
          borderBottom: "1px solid",
          borderColor: "divider",
          display: "flex",
          justifyContent: "flex-end",
          gap: 1,
        }}
      >
        <DiagramDownload
          diagram={diagram}
          fileName="diagram"
          sourceCode={initialValue}
          variant="icon"
        />
      </Box>
      <Group orientation="horizontal" style={{ flex: 1, minHeight: 0 }}>
        <Panel defaultSize="50%" minSize={100}>
          <div
            ref={editorElement}
            className={readOnly ? "readonly-mode" : ""}
            style={{ width: "100%", height: "100%" }}
          />
        </Panel>
        <Separator className="gutter" />
        <Panel defaultSize="50%" minSize={100}>
          <div
            className="sprotty-wrapper"
            ref={sprottyWrapperRef}
            style={{ height: "100%", width: "100%" }}
          >
            <div id={sprottyContainerIdRef.current}></div>
          </div>
        </Panel>
      </Group>
    </Box>
  );
}
