# 0019: Citations that are checked

**Date:** December 2026  
**Status:** Accepted

## Context

Language models state wrong things in the same tone as right ones. Students who are just learning a subject can't tell the difference. An answer that names its source can be checked, but models
also invent sources and quotes.

## Decision

Every statement from the course material carries a numbered citation, and **the server checks it**:

1. A number is only valid if the source was given to the model in this chat and the student may still open it. All others are removed.
2. The quote is picked by the server from the source, never by the model.
3. A second call to a model compares each statement with its source. The page shows the result: supported, supported in part, perhaps not supported, not checked.

A source is a page, a slide or a span of time, so the link leads to the place itself. The ideas come from the projects mpa-corpus-tool and sqa-paper-tool, see the
[acknowledgements](../../ACKNOWLEDGEMENTS.md).

## Consequences

- Invented sources and quotes can't appear in a finished answer. A wrong statement with a real source can, but it is marked in most cases.
- The third check costs a further call for each answer. It runs after the answer is shown, so nobody waits for it. It can be
  [switched off](../reference/settings.md#ai-tutor-verify).
- It is made by a model and can be wrong. The text of the answer is not changed because of it.
- An answer without citations is allowed, but says so if there was material.
- Numbers stay the same within a chat, so that one can refer to them.

How students see it is described under [Answers of the tutor](../concepts/tutor-answers.md).
