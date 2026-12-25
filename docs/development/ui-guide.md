# UI guide

For everyone who builds or redoes a page. The shell (sidebar, title bar, bottom
navigation, sheet) is finished; a page only renders what is inside the sheet.

## Tokens

All colours, radii, shadows and fonts are defined in `frontend/styles/tokens.css`, for
light and dark. Never write a hex value in a component. Tailwind and MUI read
the same tokens.

| Use                                | Tailwind                                                            | In `sx`/CSS                          |
| ---------------------------------- | ------------------------------------------------------------------- | ------------------------------------ |
| Page background, card, grey box    | `bg-canvas`, `bg-surface`, `bg-surface-muted`                       | `var(--mx-surface)`                  |
| Hovered row                        | `hover:bg-surface-hover`                                            | `"action.hover"`                     |
| Text: normal, secondary, caption   | `text-fg`, `text-fg-muted`, `text-fg-subtle`                        | `"text.primary"`, `"text.secondary"` |
| Card outline, line inside a card   | `border-line-strong`, `border-line`                                 | `var(--mx-line-strong)`, `"divider"` |
| Main action, link, progress        | `bg-primary text-on-primary`, `text-primary`                        | `"primary.main"`                     |
| States                             | `text-success`, `text-warning`, `text-error`, `text-info`           | `"success.main"`                     |
| Box in a state colour              | `bg-success-soft`, `bg-warning-soft`, `bg-error-soft`               | `var(--mx-success-soft)`             |
| Content types                      | `text-media bg-media-soft`; also `quiz`, `assignment`, `flashcards` | `var(--mx-media-soft)`               |
| Radius: control, list item, card   | `rounded-control`, `rounded-box`, `rounded-card`                    | `"var(--mx-radius-card)"`            |
| Shadow, only for things that float | `shadow-float`, `shadow-popover`                                    | `"var(--mx-shadow-float)"`           |
| Source code                        | `font-mono`                                                         | `var(--mx-font-mono)`                |

Text sizes: page title 32px, section `text-[19px]/6 font-medium`, item title
`text-base font-medium`, body 15px (the default), secondary `text-sm`, captions
`text-[13px]`, chips `text-xs`. Nothing smaller than 12px.

After changing a colour run `node scripts/check-contrast.mjs` in `frontend/`.

## Breakpoints

| Width      | Tailwind             | MUI  | What changes                                       |
| ---------- | -------------------- | ---- | -------------------------------------------------- |
| from 600px | (`sm:` is 640px)     | `sm` | Dialogs float instead of filling the screen        |
| from 900px | `wide:`, `max-wide:` | `md` | Sidebar instead of title bar and bottom navigation |

Write the phone version first and add `sm:` or `wide:` for more room. Use
`useIsWide()` only when the markup has to differ, not for styling.

## Components

**Page header.** On phones the title moves into the bar at the top. `back` is a
link with a name, or `true` for the previous page.

```tsx
<PageHeader
  title="Ports and adapters"
  subtitle="Java, due 19 Jan"
  back={{ href: `/courses/${courseId}`, label: course.title }}
  actions={<Button variant="contained">Open in EduIDE</Button>}
/>
```

Layouts pass `inLayout`, so the header of a page inside wins on phones.
`Heading` is the old name of this component.

**Tabs** between sub-pages (for tabs without an own URL use MUI's `Tabs`):

```tsx
<NavTabs label="Course" tabs={[{ label: "Forum", href: `${base}/forum` }]} />
```

**Card.** `muted` is the grey box for the one thing that should stand out.

```tsx
<Card as={Link} href={url}>…</Card>
<Card muted>Next up in chapter 2</Card>
```

**Dialog.** Fills the screen on phones; `compact` for short questions. Forms
use `Form` and `FormSection` inside. For yes/no questions there is
`useConfirmation()`.

```tsx
<AppDialog
  open={isOpen}
  title="Add chapter"
  onClose={close}
  actions={<Button variant="contained">Save</Button>}
>
  …
</AppDialog>
```

**Empty, error and loading**

```tsx
<EmptyState title="No submissions yet" action={<Button>Upload</Button>}>
  Your files appear here after the upload.
</EmptyState>
<ErrorState message={error.message} onRetry={retry} />
<LoadingState />
```

`PageError` is header and `ErrorState` for a whole page.

**Content type**

```tsx
<TypeChip type="quiz">Quiz</TypeChip>
```

Buttons, inputs, menus and progress bars come from MUI and are styled in
`frontend/src/theme.ts`. One `variant="contained"` per view, `outlined` for the rest.

## Rules

1. Targets are at least 44px high on phones: `min-h-tap` on own links and
   buttons. MUI buttons do this by themselves.
2. No fixed pixel widths for layout. Use `w-full max-w-…`, `flex-wrap`, or
   `grid-cols-1 sm:grid-cols-2`. Flex children with text need `min-w-0`.
3. The page itself never scrolls sideways. Tables become a list on phones, or
   scroll inside a box: `<div className="overflow-x-auto">`.
4. Never show a state by colour alone. Add an icon or a word ("Failed", "Done").
5. Nothing may depend on hover or on dragging. Offer a tap or button as well;
   HTML5 drag and drop does not work on touch screens.
6. Icon buttons need an `aria-label`; decorative images get `alt=""`.
7. On MUI components set properties that MUI sets itself (width, padding, flex,
   colour) with `sx`. A Tailwind class loses against them.
8. GraphQL: always select `id` on objects that have one. Otherwise Relay
   stores them apart, and other queries for the same object lose their data.
9. Check a page at 375px, at 900px and at 1366px.
10. Live data comes from a subscription, not from polling. Events sent while the
    connection was down are lost, so load the data again in
    `onReconnect(listener)` from `src/RelayEnvironment.ts`.
11. Links and navigation come from `@/src/navigation`. A new page needs an entry in
    `src/routes.tsx`. Call `notFound()` while rendering if the address names
    something that can't exist.
12. Tell why a request failed with `errorText(error)` from
    `@/src/request`, or send the mutation with `useRequest`, whose errors already
    have a text. Ask before something is deleted with `useConfirmation()`:
    `confirm({ title, message, confirmText: "Delete", severity: "error" })`.
13. What administrators can switch off is hidden with
    `usePublicSettings(courseId).isOn("media.forum.enabled")` from
    `@/src/publicSettings`, gamification with `useFeatures` or
    `<GamificationGuard feature="items">`.
14. A page needs no loading state for its first data: `src/routes.tsx` shows the
    outline of a page inside the shell. Use `<Suspense>` with `<LoadingState />`
    for parts that load on their own.
