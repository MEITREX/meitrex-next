import { useMemo } from "react";
import "./ContentViewer.css";
import { sanitize } from "./sanitize";

/** Shows formatted text from the server, without anything that could run. */
export default function ContentViewer({
  htmlContent,
}: {
  htmlContent: string;
}) {
  const html = useMemo(() => sanitize(htmlContent), [htmlContent]);

  return (
    <div className="prose-styles" dangerouslySetInnerHTML={{ __html: html }} />
  );
}
