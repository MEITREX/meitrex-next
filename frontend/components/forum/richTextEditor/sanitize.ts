import DOMPurify from "dompurify";

const purifier = DOMPurify(window);

const OTHER_ATTRIBUTES = [
  ...["start", "data-type", "data-id", "data-label"],
  "data-mention-suggestion-char",
];

/** The same as EDITOR_MARKUP in PostText.kt: what the editor produces. */
const EDITOR_MARKUP = {
  ALLOWED_TAGS: [
    ...["p", "br", "hr", "strong", "b", "em", "i", "u", "s", "code", "pre"],
    ...["blockquote", "ul", "ol", "li", "h1", "h2", "h3", "h4", "h5", "h6"],
    ...["a", "span", "#text"],
  ],
  ALLOWED_ATTR: ["href", "class", ...OTHER_ATTRIBUTES],
  ALLOW_DATA_ATTR: false,
  ALLOW_ARIA_ATTR: false,
  ALLOWED_URI_REGEXP: /^(https?|mailto):/i,
  // These are not addresses, so the expression above is not for them.
  ADD_URI_SAFE_ATTR: OTHER_ATTRIBUTES,
};

purifier.addHook("afterSanitizeAttributes", (element) => {
  if (element.tagName === "A") {
    element.setAttribute("rel", "noopener noreferrer nofollow");
  }
  // Any other class could give text the look and place of a part of the app.
  const classes = [...element.classList].filter((name) =>
    element.tagName === "CODE"
      ? name.startsWith("language-")
      : element.tagName === "SPAN" && name === "mention",
  );
  if (classes.length) element.className = classes.join(" ");
  else element.removeAttribute("class");
});

/** Leaves only simple formatting, whatever the server has let through. */
export function sanitize(html: string) {
  return purifier.sanitize(html, EDITOR_MARKUP);
}
