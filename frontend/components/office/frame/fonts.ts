/**
 * Carlito and Caladea in place of Calibri and Cambria, where those are missing.
 * They have the same widths, so lines and pages break as in Office.
 *
 * The library has all that is needed for this: it finds out which fonts a file
 * uses and which are installed, and loads replacements before it measures any
 * text. But it asks Google for them. The frame may not talk to anybody, so
 * these requests are answered here, with the font files of this application.
 */
const GOOGLE_FONTS = "https://fonts.googleapis.com/";

const nativeFetch = globalThis.fetch;

globalThis.fetch = async (input, init) => {
  const url = input instanceof Request ? input.url : String(input);
  if (!url.startsWith(GOOGLE_FONTS)) return nativeFetch(input, init);
  const family = new URL(url).searchParams.get("family")?.split(":")[0];
  if (family !== "Carlito" && family !== "Caladea") return new Response("");
  const styles = await import("./fontStyles");
  return new Response(
    family === "Carlito" ? styles.carlito() : styles.caladea(),
  );
};

export {};
