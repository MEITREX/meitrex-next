import { DiagramEngine } from "@hylimo/diagram";
import { SVGRenderer } from "@hylimo/diagram-render-svg";
import { describeErrors } from "./diagramErrors";

const engine = new DiagramEngine([], 1_000_000);
const renderer = new SVGRenderer();

/** Draws a diagram as SVG without the editor. Fails with a readable text. */
export async function renderDiagram(source: string) {
  const { errors, layoutedDiagram } = await engine.render(source, {
    theme: "light",
    primaryColor: "#000000",
    backgroundColor: "#ffffff",
    enableFontSubsetting: true,
    enableExternalFonts: false,
  });
  const problem = describeErrors(errors, source);
  if (problem) throw new Error(problem);
  if (!layoutedDiagram) throw new Error("The code draws no diagram.");
  // text as paths, because a picture can't load fonts
  return renderer.render(layoutedDiagram.rootElement, true);
}
