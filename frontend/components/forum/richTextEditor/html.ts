/** The text of a post without its formatting. Nothing in it is run or loaded. */
export function htmlToText(html: string) {
  const { body } = new DOMParser().parseFromString(
    // Otherwise the last word of a paragraph and the first of the next join.
    html.replace(/<\/(p|li|pre|h\d)>|<br\s*\/?>/gi, "$& "),
    "text/html",
  );
  return (body.textContent ?? "").replace(/\s+/g, " ").trim();
}

/** Editors give "<p></p>" for an empty text. */
export const isBlank = (html: string) => htmlToText(html) === "";
