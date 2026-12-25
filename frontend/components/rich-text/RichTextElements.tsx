import { RichTextElementsMediaRecordQuery } from "@/__generated__/RichTextElementsMediaRecordQuery.graphql";
import { ContentMediaDisplay } from "@/app/courses/[courseId]/media/[mediaId]/ContentMediaDisplay";
import { ErrorOutlined } from "@mui/icons-material";
import { CircularProgress } from "@mui/material";
import {
  type ComponentPropsWithRef,
  type HTMLAttributes,
  type ReactNode,
  type Ref,
  Suspense,
} from "react";
import { ErrorBoundary } from "react-error-boundary";
import { graphql, useLazyLoadQuery } from "react-relay";
import type { CustomElement, CustomText } from "./slateText";

type ElementAttributes = HTMLAttributes<HTMLElement> & { ref?: Ref<any> };

/** One block of rich text, in the editor and in the rendered text. */
export function BlockElement({
  element,
  attributes,
  children,
}: {
  element: Exclude<CustomElement, { type: "mediaRecord" }>;
  attributes?: ElementAttributes;
  children: ReactNode;
}) {
  const style = { textAlign: element.align };
  switch (element.type) {
    case "block-quote":
      return (
        <blockquote
          className="my-2 border-l-2 border-line-strong pl-4 text-fg-muted italic"
          style={style}
          {...attributes}
        >
          {children}
        </blockquote>
      );
    case "bulleted-list":
      return (
        <ul style={style} className="list-inside list-disc" {...attributes}>
          {children}
        </ul>
      );
    case "numbered-list":
      return (
        <ol style={style} className="list-inside list-decimal" {...attributes}>
          {children}
        </ol>
      );
    case "list-item":
      return (
        <li style={style} {...attributes}>
          {children}
        </li>
      );
    case "heading-one":
      return (
        <h4 style={style} className="text-[19px]/7 font-medium" {...attributes}>
          {children}
        </h4>
      );
    case "heading-two":
      return (
        <h5 style={style} className="text-[17px]/6 font-medium" {...attributes}>
          {children}
        </h5>
      );
    default:
      return (
        <p style={style} {...attributes}>
          {children}
        </p>
      );
  }
}

export function TextLeaf({
  leaf,
  attributes,
  children,
}: {
  leaf: CustomText;
  attributes?: ComponentPropsWithRef<"span"> & { "data-slate-leaf"?: true };
  children: ReactNode;
}) {
  if (leaf.bold) children = <strong>{children}</strong>;
  if (leaf.code) {
    children = (
      <code className="rounded-sm bg-surface-muted px-1 font-mono">
        {children}
      </code>
    );
  }
  if (leaf.italic) children = <em>{children}</em>;
  if (leaf.underline) children = <u>{children}</u>;
  return <span {...attributes}>{children}</span>;
}

export function MediaRecord({ id }: { id: string }) {
  return (
    <ErrorBoundary FallbackComponent={MissingMediaRecord}>
      <Suspense fallback={<CircularProgress size={24} aria-label="Loading" />}>
        <LoadedMediaRecord id={id} />
      </Suspense>
    </ErrorBoundary>
  );
}

function LoadedMediaRecord({ id }: { id: string }) {
  const { mediaRecordsByIds } =
    useLazyLoadQuery<RichTextElementsMediaRecordQuery>(
      graphql`
        query RichTextElementsMediaRecordQuery($id: UUID!) {
          mediaRecordsByIds(ids: [$id]) {
            id
            ...ContentMediaDisplayFragment
          }
        }
      `,
      { id },
    );
  const record = mediaRecordsByIds[0];
  if (!record) return <MissingMediaRecord />;
  return <ContentMediaDisplay _record={record} onProgressChange={() => {}} />;
}

function MissingMediaRecord() {
  return (
    <div className="flex w-fit items-center gap-1 rounded-control bg-error-soft px-2 py-1 text-sm text-error">
      <ErrorOutlined fontSize="small" />
      This media file no longer exists
    </div>
  );
}
