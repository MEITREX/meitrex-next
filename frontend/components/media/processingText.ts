/** Null where a missing part is wanted and staff need not hear of it. */
const WARNINGS: Record<string, string | null> = {
  HIDDEN_SLIDES_IGNORED:
    "Hidden slides are left out of the PDF, the search and the tutor. Students can still see them in the original file.",
  NOTES_IGNORED: "Speaker notes are left out of the search and the tutor.",
  TITLES_UNREADABLE: "The titles of the slides could not be read.",
  FURTHER_PICTURES_IGNORED: "Only the first picture in this file is used.",
  PAGE_UNREADABLE: "A page could not be read.",
  TEXT_TRUNCATED: "A page has too much text; the end of it is left out.",
  VIDEO_UNREADABLE: "The picture of this video could not be read.",
  AUDIO_UNREADABLE: "The sound of this file could not be read.",
  TRANSCRIPTION_SKIPPED:
    "There is no transcript, because no model for speech is set up.",
  IMAGES_SKIPPED:
    "Text in pictures is not read, because no model for pictures is set up.",
  ENRICHMENT_SKIPPED:
    "There are no summary and tags, because no model for them is set up.",
  TRANSCRIPTION_FAILED: "The transcript could not be made completely.",
  IMAGES_FAILED: "Some pictures could not be read.",
  ENRICHMENT_FAILED: "Summary and tags could not be made.",
  TRANSCRIPTION_OFF: null,
  IMAGES_OFF: null,
  ENRICHMENT_OFF: null,
};

const FAILURES: Record<string, string> = {
  TOO_LARGE: "The file is too large.",
  UNSUPPORTED_TYPE: "Files of this type can't be processed.",
  ENCRYPTED: "The file is protected with a password.",
  CORRUPT: "The file is damaged.",
  CONVERSION_FAILED: "The file could not be converted to a PDF.",
  TIMEOUT: "It took too long.",
  INVALID_RESULT: "The document service sent a result that can't be used.",
  CRASHED: "The program stopped while it worked on this file.",
};

/** Plain words for a warning of the processing; null if it is of no interest. */
export function warningText(code: string): string | null {
  const pages = /^(\d+)_PAGES_UNREADABLE$/.exec(code)?.[1];
  if (pages) {
    return pages === "1"
      ? "1 page could not be read."
      : `${pages} pages could not be read.`;
  }
  // A new warning is better shown as it is than not at all.
  return code in WARNINGS ? WARNINGS[code] : code;
}

/** Plain words for a failure, which comes as "CODE: details". */
export function failureText(failure: string): string {
  const [code] = failure.split(":", 1);
  if (code in FAILURES) return FAILURES[code];
  if (code.startsWith("MODEL_")) return "The language model did not work.";
  return `The server had a problem with it (${failure}).`;
}
