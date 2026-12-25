# 0022: Design direction D: the known MEITREX, cleaned up

**Date:** December 2026  
**Status:** Accepted for now

## Context

The pages of the first platform had grown over years. They used different colours, distances and components, and many could not be used on a phone.

Four directions were drawn before anything was changed. All showed the same four screens with the same content: a course and a programming exercise with the tutor on a computer, a course and the
tutor on a phone.

| Direction | Idea |
|---|---|
| A, workbench | Dense areas with much information at once |
| B, path | Made for the phone first, a route with one next stop |
| C, reading room | Calm, led by the text |
| D, evolved MEITREX | The present application, cleaned up |

## Decision

**Direction D.** The structure that users know stays: navigation at the side, the content on a sheet, blue as the main colour. What changes is that all pages follow the same rules. The choice was made "for now".

## Consequences

- Colours, corners, shadows and fonts are defined in one file. Changing the look means changing the file and not the pages.
- Each page works from a width of 375 pixels on. On phones the navigation is at the bottom.
- Text has a contrast of at least 4.5 to 1. A state is never shown by colour alone. Controls are at least 44 pixels high on phones.
- Pages must still look complete if gamification is switched off.
- The rules are in the [UI guide](../development/ui-guide.md). It is binding for new pages.
