import { useIsWide } from "@/src/useIsWide";
import { DiagramEditor, type DiagramEditorProps } from "./DiagramEditor";
import { DiagramPreview } from "./DiagramPreview";

/** The editor on large screens, and a picture of the diagram on phones. */
export function Diagram(props: DiagramEditorProps) {
  if (useIsWide()) return <DiagramEditor {...props} />;
  return (
    <DiagramPreview
      title={props.title}
      source={props.value}
      hint={
        !props.readOnly &&
        "This is only a preview. To change the diagram, open this page on a larger screen."
      }
    />
  );
}
