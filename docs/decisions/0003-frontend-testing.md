# 0003: Testing the frontend mainly by hand

**Date:** 17 May 2023  
**Status:** Kept for the look of pages; behaviour is also checked through the API

## Context

The team compared unit tests, visual tests, integration tests and manual tests for the web application.

- Tests of single components are tied closely to the code, have to be changed often, and don't find wrong styling.
- Visual tests, which compare a page with a picture of it, seemed attractive.
- Integration tests open the page in a browser and click through it.

Jest, Cypress and Playwright were tried. Jest was hard to set up and has no real browser. Cypress can't test states such as "hover". Component
tests of Playwright were still experimental, and gave different results for the same component.

## Decision

Pages are tested mainly by hand, with defined test cases. Automatic integration tests are added where they help and are easy to write.

## Consequences

- There are still no automatic tests of pages. The frontend is checked by the TypeScript compiler, ESLint, the check of the GraphQL queries against
  the schema, and a script for the contrast of colours. The [UI guide](../development/ui-guide.md) names the widths at which a page has to be looked at.
- The behaviour behind the pages is tested in the backend: each module through its GraphQL interface with a real database, and scenarios
  over the whole application.
- The reasons against Playwright date from 2023. Tests of the most important paths in a real browser would be the first thing to
  look at again.
