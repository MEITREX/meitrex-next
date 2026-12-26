# Frontend

The web application is a single-page application: React, React Router, Relay, MUI and Tailwind CSS, built with Vite. How to
start it is in [Set up](setup.md); commands and variables are in the [README](../../frontend/README.md). This page
explains how it is put together. How it looks and behaves is in the [UI guide](ui-guide.md).

## From address to page

1. `src/main.tsx` reads `/config.json`, sets up sign-in and Relay, and shows the routes. The container writes this file
   when it starts, so one image fits every installation.
2. `src/routes.tsx` lists all addresses. Each names a file `page.tsx` below `app/`, in folders named like the address:
   `/courses/:courseId/forum` is `app/courses/[courseId]/forum/page.tsx`. Pages are loaded when somebody opens them.
3. `components/AppShell.tsx` draws the frame around the page: sidebar, title bar, bottom navigation on phones.
4. The page sends its query and renders components.

To add a page, create the file and add the route. `pnpm lint` fails if one of them is missing.

Use `Link`, `useRouter` and `useParams` from `@/src/navigation`, not from React Router. Addresses such as `../forum` are then
relative to what is in the address bar.

`useRouter` stays within the app and refuses addresses of other sites. Links to those are ordinary `Link`s.

## Sign-in

Every tab has its own tokens, in `sessionStorage`. The server accepts a refresh token only once, so tabs must not share
them. A new or duplicated tab signs in through the session at Keycloak, which the user sees only as a moment of loading.
`src/SessionManager.ts` renews the tokens. If Keycloak refuses the refresh token, it signs in again in a hidden frame,
and the page stays as it is. That needs Keycloak on the same site as the application (`learn.example.org` and
`sso.example.org`), because browsers keep cookies of other sites from frames. Signing out in one tab closes the others. A tab that comes back
later, for example with "Reopen closed tab", finds its session in the list of ended ones (`src/tab.ts`) and forgets its
tokens.

## Data

Every component asks for what it shows, in a fragment next to it:

```tsx
export function StudentFlashcard({ _flashcard }: { _flashcard: StudentFlashcard$key }) {
  const flashcard = useFragment(
    graphql`
      fragment StudentFlashcard on Flashcard {
        itemId
        sides { label text }
      }
    `,
    _flashcard,
  );
```

The page collects the fragments in one query, so opening a page takes one request. Relay keeps the answers by `id`:
if a mutation returns the changed fields together with the `id`, every place that shows them is up to date.

The queries are checked against `src/schema.graphql`. After a change of the schema run `pnpm merge-schema`, which builds it
from the files of the backend. The files in `__generated__` are not in git. `pnpm dev` writes them all the time, `pnpm relay` once.

A subscription can lose its connection. Events in between are not sent again, so load the data again with
`onReconnect` from `src/RelayEnvironment.ts`.

## Requests

`src/request.ts` treats errors the same way everywhere:

```tsx
const [markCard, isRunning] = useRequest<MarkFlashcardMutation>(mutation);

try {
  await markCard({ itemId, marked: true });
} catch (error) {
  toast.error(errorText(error));
}
```

`errorText` knows better words for some codes of the server than the server itself. If your code needs them, add them to the table in that
file. `hasErrorCode(error, "NOT_AVAILABLE")` asks for one code.

## What is switched on

Many features can be off, for everybody or in one course.

- `usePublicSettings(courseId).isOn("…")` reads [settings](../reference/settings.md) that are public.
- `useFeatures` does the same for gamification and also knows what the user has chosen.

Leave out what is off. Don't show it as disabled, because users can't do anything about it.

Whether somebody sees the student view or the lecturer view is in `src/currentView.tsx`. It decides about the display only. The
server checks what is [allowed](permissions.md).

## Folders

| Folder | Content |
|---|---|
| `app/` | Pages |
| `components/ui/` | Card, dialog, header, empty, loading and error state. Look here first |
| `components/shell/` | Frame around all pages |
| `components/<area>/` | Parts of one area, such as `quiz`, `programming`, `tutor` |
| `src/` | What isn't visible: routes, requests, settings, theme |
| `styles/` | Tokens and global styles |
| `scripts/` | Checks and plugins for the build |
| `keycloak-theme/` | Sign-in pages |

## Size

The start page has to load quickly on a phone. Large libraries, such as the editor for UML diagrams, the PDF viewer and Monaco, must
be imported only by code that is itself loaded on demand, with `React.lazy` or `import()`. Office files are drawn in a frame of their own,
see [Office viewer](../design/office-viewer.md).
