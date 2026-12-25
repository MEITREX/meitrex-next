# 0020: Office files shown in the browser without conversion

**Date:** December 2026  
**Status:** Accepted

## Context

Lecturers upload PowerPoint, Word and Excel files. Browsers can't show them. The usual way is to convert them to PDF on the server and show that. This loses things: Excel files become
pages, hidden slides disappear, and nothing can be shown before the conversion is done.

## Decision

The browser draws the original file itself, with the library `@silurus/ooxml`. The design comes from the project note.

The library is young, has one maintainer, and the files come from anybody. So it runs in a **sandboxed frame**: a page without an origin, without access to the
session, to the storage of the browser or to the network. The application hands the file in and treats everything that comes out as untrusted.

## Consequences

- Files appear at once, and as they were made. Excel sheets stay sheets.
- An error in the library can harm the frame, but not the account of the reader. Limits for the size of files protect against those that use too much memory.
- **A PDF is still made** in the background, because the search and the tutor count pages in it. Slides with hidden ones in between are translated from one to the other.
- In Word files the page breaks can differ from the PDF. So a page number from the search does not lead to an exact page there.
- Some fonts are replaced. Links, sound and video in the files don't work.
- The web server needs a rule of its own for the frame.

The details are described in the
[documentation of the viewer](../design/office-viewer.md).
