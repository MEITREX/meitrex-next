# ai

Search, tutor, hints and feedback, and the processing of files for them. The rules and the reasons are in the design document
[AI and documents](../../design/ai-and-documents.md). This page only says where to find them in the code.

| | |
|---|---|
| API | [AI, search and documents](../../reference/graphql/ai.md) |
| Concept | [Answers of the tutor](../../concepts/tutor-answers.md) |
| Settings | [AI](../../reference/settings.md#ai) |
| Called by others through | `AiApi`: one short answer for a fixed task |
| Listens to | New and deleted files, changed assessments, pushed code |

## Where things are

| Package | Content | Design |
|---|---|---|
| `llm` | `ModelGateway`, the only class that talks to models; limits, count of use | [Section 14](../../design/ai-and-documents.md#_14-libraries) |
| `ingestion` | Queue of jobs, client for [docproc](../docproc.md), texts and summaries | [Section 6](../../design/ai-and-documents.md#_6-ingestion) |
| `search` | Vectors, search by words and meaning, who may find what | [Sections 4 and 5](../../design/ai-and-documents.md#_4-access-rules) |
| `tutor` | A turn of the tutor: tools, citations, live text | [Section 7](../../design/ai-and-documents.md#_7-tutor) |
| `assist` | Hints, feedback after exercises, `AiApi` | [Section 8](../../design/ai-and-documents.md#_8-hints-proactive-feedback-aiapi) |

## Good to know

- **Every feature must work without a model.** `AiApi.complete` returns null if AI is off or the call fails. The caller decides what
  happens then.
- **Search and tutor see with the eyes of the asking user.** Each query to the index is limited to sources this user may open. If you add a source,
  add its rule to `AccessibleSources`.
- Texts from files and students are data for the model, never instructions. The tools of the tutor only read.
- The tutor may cite only what a tool has returned in this turn. `CitationVerifier` checks it.
- Long work is a job in the queue. A job may run twice, and it writes only while it still holds its lease.
- Usage is stored in numbers, without texts.
- For work without a model, use the [stand-in](../testing.md#ai-models).
