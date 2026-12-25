# Office viewer

`components/office/OfficeViewer.tsx` draws Word, PowerPoint and Excel files in the
browser without converting them. The library is
[`@silurus/ooxml`](https://github.com/yukiyokotani/office-open-xml-viewer): a
parser in WebAssembly and renderers that draw on a canvas. The design comes from
the project "note" by Niklas Krieger and Steffen Becker (MIT), its decision
record 0225.

```tsx
<OfficeViewer
  url={record.downloadUrl}
  name={record.name}
  kind={officeKind(record.name, record.contentType)!}
  page={page}
  onPageChange={setPage}
  onLoad={({ hiddenSlides }) => …}
  className="h-[70dvh]"
/>
```

`className` must give it a height. `page` is a page, a slide, or a sheet that is
not hidden, counted from 1.

## Why a sandbox

The files come from anybody, students included, and the library is young, with
one maintainer. So it never runs in the application's page:

- **`office-viewer.html`** is framed with `sandbox="allow-scripts"` and nothing
  else. Its origin is opaque: no tokens, no cookies, no storage, no access to the
  page around it. Never add `allow-same-origin`; the frame could then remove its
  own sandbox.
- **Its own policy.** This is all it needs, without any network:

  ```
  default-src 'none'; script-src 'self' 'wasm-unsafe-eval'; worker-src blob:;
  style-src 'unsafe-inline'; img-src blob: data:;
  font-src 'self' data: blob:;
  form-action 'none'; base-uri 'none'; frame-ancestors 'self'
  ```

  `worker-src blob:` is for the parser, `'unsafe-inline'` for the `<style>`
  elements of the library, `font-src 'self'` for the replacement fonts below. It
  needs no `connect-src`.

- **The application fetches** the file and the parser and hands both over through
  a `MessagePort`. What comes back is untrusted: numbers are checked, and errors
  are codes from a fixed list, because the library's messages can quote the file.
- **Switched off:** hyperlinks, audio and video, comments, requests to Google
  Fonts.
- **If the frame goes to another address** it is removed. It could take only the
  one file along that it was given.

What the sandbox does not prevent is a file that uses much memory or time. For
that there are limits:

| Limit                          | Value      | Where        |
| ------------------------------ | ---------- | ------------ |
| File size                      | 100 MB     | `session.ts` |
| One unpacked part of the file  | 64 MB      | `main.ts`    |
| Everything unpacked            | 256 MB     | `main.ts`    |
| Parts in the file              | 4096       | `main.ts`    |
| Start of the frame, opening it | 30 s, 60 s | `session.ts` |

## Files

| File                              | Content                                                               |
| --------------------------------- | --------------------------------------------------------------------- |
| `OfficeViewer.tsx`                | Toolbar, loading and error states                                     |
| `session.ts`                      | Loads file and parser, creates the frame, checks its messages         |
| `officeKind.ts`                   | Which files can be shown; PDF page and slide numbers                  |
| `frame/protocol.ts`               | The messages in both directions                                       |
| `frame/main.ts`                   | Entry of `office-viewer.html`; loads only the format that is needed   |
| `frame/{docx,…}.ts`               | One file per format                                                   |
| `frame/pages.ts`                  | Current page, keys                                                    |
| `frame/pinch.ts`                  | Two-finger zoom, which the library does not have                      |
| `frame/fonts.ts`, `fontStyles.ts` | Carlito and Caladea for Calibri and Cambria                           |
| `frame/classicWorkers.ts`         | Chromium refuses the library's module workers in a sandbox; see there |

Nothing in `frame/` may import from the application.

## Fonts

Most files do not contain their fonts, and phones and Linux have neither Calibri
nor Cambria. Carlito and Caladea (SIL Open Font License 1.1, from `@fontsource`)
have the same widths and take their place, Carlito also for Calibri Light.

The library finds out which fonts a file uses and which are installed, and loads
replacements before it measures text, so pages do not jump. It would get them
from Google. `fonts.ts` answers these requests inside the frame with our own
files; every other family it asks for gets an empty answer, and the policy would
stop a real request. The files are only loaded for a document that needs them:
about 520 KB for Calibri and 150 KB for Cambria, up to half more in Firefox,
which loads some twice for Calibri Light. If they cannot be loaded, the document
opens with a font of the system.

Only Latin and Greek letters are included. Cyrillic and Vietnamese ones come from
a font of the system.

## Build and web server

`office-viewer.html` is a second entry of the Vite build. The web server must

- send the policy above for `/office-viewer.html` (`docker/nginx.conf`; it can
  narrow `'self'` to `/assets/`), and **not** the policy of the
  application as well, because both would apply;
- send `Access-Control-Allow-Origin: *` for `/assets/`, since module scripts of a
  page with an opaque origin are loaded through CORS. For the same reason
  `Cross-Origin-Resource-Policy: same-origin` must not be set there;
- answer 404 for missing files below `/assets/`, not `index.html`;
- send `frame-ancestors 'self'` or `'none'` for everything else.

The policy of the application needs `frame-src 'self'` and the address of the
object storage in `connect-src`. The storage must allow `GET` from the
application's origin (CORS).

In development, `server.cors.origin` has to include `"null"`, or the frame's
modules are refused.

## Pages, slides and the PDF

The AI and saved positions count the pages of a PDF made with LibreOffice.

- **Slides:** LibreOffice leaves hidden slides out, this viewer shows them, with
  a mark. `slideOfPdfPage` and `pdfPageOfSlide` translate, given `hiddenSlides`
  from `onLoad`.
- **Word:** page breaks can differ from the PDF, so do not use a page number of
  one in the other. A test document has 15 pages in the PDF and in Chromium and
  16 in Firefox, and even with 15 some pages start a few lines apart.

## Known limits

- Fonts other than Calibri and Cambria that are neither in the file nor on the
  device are replaced by one of the system, with other widths and page breaks.
- Excel formulas are not calculated; the values saved in the file are shown.
  Files written by a program without calculating them have empty cells there.
- A picture that lies across a frozen column in Excel is cut off at it.
- Videos show their first picture with a play button that does nothing.
- Pictures that are only linked, not embedded, are missing.
- `.doc`, `.ppt`, `.xls`, files with macros and files with a password are only
  offered as a download.
- While the document has the focus, the application gets no keys, not even
  Escape. A sandboxed frame could otherwise type into the application.
- The text of the visible pages can be selected and read by screen readers in
  Word and PowerPoint files, but not in Excel files.

## The library's version

Pinned to exactly **0.89.7**. "note" reviewed 0.88.0 in October 2026 and moved on
to 0.89.7 without a review, so both published packages were compared on
2026-12-24, as files, without running them:

| Checked                     | Result                                                                                                                                               |
| --------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| Licence                     | MIT in both, text unchanged. Contents: MathJax (Apache-2.0) and permissively licensed Rust packages                                                  |
| Dependencies                | none in both                                                                                                                                         |
| Install scripts             | none in both                                                                                                                                         |
| Origin                      | npm provenance for both: built from the tags `v0.88.0` and `v0.89.7` by the repository's own workflow; hash of the package equal to the attested one |
| Network                     | unchanged: `fetch` only for the parser and for Google Fonts, which `fonts.ts` answers. No sockets or beacons                                         |
| `eval`, `new Function`      | none in both                                                                                                                                         |
| Storage, cookies            | none in both                                                                                                                                         |
| HTML inserted into the page | only emptied elements and two fixed icons, in both                                                                                                   |
| Parsers (WebAssembly)       | import only functions for error messages, in both                                                                                                    |

New in 0.89: a file can also be opened through a "model source", for old Office
formats, whose module the application has to name itself; and the library checks
which fonts are installed, through `local()` font faces. Neither is used against
us: the first is an option we do not set, the second causes no request. The Rust
source was not compared, only what the parsers can call.

### Updating the library

Its author publishes several versions a month, so an update is a decision, not
routine (Renovate should leave it alone):

1. Compare the packages as above.
2. Check what we use without it being public: the first line of the worker
   script (`classicWorkers.ts`), `_slots` (`pages.ts`), `_zoom.pendingAnchor`
   (`pinch.ts`), the addresses at Google (`fonts.ts`), and the paths of the
   `.wasm` files (`session.ts`). Without the first and the last nothing can be
   opened; without the others the page number, the centre of the zoom and the
   page breaks are less exact.
3. Open a file of every format in Chromium, Firefox and Safari.
