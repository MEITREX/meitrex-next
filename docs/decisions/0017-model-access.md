# 0017: One interface for all AI models

**Date:** December 2026  
**Status:** Accepted

## Context

The tutor, hints, the search by meaning, transcripts and the evaluation of UML diagrams need AI models. In the first platform, several services called Ollama, each with
its own configuration, and others ran models themselves. Universities differ in what they may use: a server of their own, or a provider.

## Decision

- All calls go through **one interface that is compatible with that of OpenAI**, at one address with one key. Providers and local servers offer it, and a
  gateway such as LiteLLM can stand in between.
- Each task has a **role**: chat, helper tasks, checking, images, transcripts, embedding, ranking. The operator names a model for each role. A role without a model
  switches off what needs it.
- The core uses the official library `openai-java` behind one class of its own. **Spring AI was left out.** It wraps the same library, one major version behind,
  and what it adds we need to write ourselves, because of access rights, numbered sources and stored answers.
- No model runs in our containers.

## Consequences

- A model can be changed without changing code. After a change of the embedding model, all texts are calculated anew in the background.
- The loop in which a model uses tools is our own code. It runs with the rights of the student who asks.
- Limits for each user and the count of what was used are in one place.
- AI is **off** until an operator gives an address. Everything else works without it.
- The library is large (48 MB). It could be replaced within the one class.

See the [design document](../design/ai-and-documents.md#_3-3-model-roles).
