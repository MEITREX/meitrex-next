# 0001: TypeScript, React and Next.js

**Date:** May 2023  
**Status:** Partly replaced: Next.js by [0021](0021-single-page-application.md), the rest kept

## Context

The first developers had to choose a language, a framework and a set of components for the web application. Students
continue the project in changing teams, so what many people know was worth more than what is new.

## Decision

- **TypeScript** instead of JavaScript, for safety in a large application and because people who know Java find their way.
- **React**, because it is popular, well documented and has been around since 2013. Some of the team knew it already.
- **Next.js** on top of React, for its handling of styles, images, scripts and data, and the time a page takes to load.
- **Tailwind CSS** for layout, because only the styles in use end up in the result.
- **Material UI** for basic components such as buttons, switches and icons.
- Blue and violet as the main colours, after examples from the product owners.

Svelte was left out because of its small community and an uncertain future compared with React or Angular, Vue because hardly anybody
in the team knew it.

## Consequences

- TypeScript, React, Tailwind and Material UI are still in use, in current versions.
- Next.js was given up in December 2026, see [0021](0021-single-page-application.md). Its strengths are for pages that are rendered on a server,
  and MEITREX has none.
- The colours are now defined in one place, see [0022](0022-design-direction.md).
