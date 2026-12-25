# 0021: A single-page application with Vite instead of Next.js

**Date:** December 2026  
**Status:** Accepted

## Context

The web application was built with Next.js, see [0001](0001-frontend-technologies.md). Next.js is made for pages that a server renders, so that they appear quickly and search engines can read them.

MEITREX has little of that. Everything is behind a sign-in, nothing should be indexed, and the pages behave like an application: they load data, stay open and are changed by events. The pages were rendered in the
browser anyway. The server was needed all the same, as one more process to run and to update.

## Decision

The web application is a **single-page application, built with Vite**. React, Relay, Material UI and Tailwind stay. React Router replaces the routing of Next.js. The result is a set of files that any web
server can deliver.

## Consequences

- No Node.js runs in an installation. The container holds a web server and files.
- The same files work for every installation. Its addresses are read when the page starts.
- The policy for what a page may load is set by the web server and is the same for each page.
- The whole application is loaded page by page, on demand. The first visit loads a common part first.
- Without JavaScript nothing is shown. That was the case before, too.
- The folders in `app/` are still named like the addresses, but the list of all pages is in `src/routes.tsx`. A new page has to be entered there.
- Pages should use `src/navigation` and not React Router itself, so that another change stays small.

The commands are in the [README of the frontend](../../frontend/README.md).
