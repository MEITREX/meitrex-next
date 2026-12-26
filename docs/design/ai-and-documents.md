# AI and document processing

Tutor chat, search, hints, feedback and the processing of uploaded files. Implementation: `backend/modules/ai` (Kotlin, schema `ai`) and `services/docproc` (stateless Python worker, own image). The code is the reference for tables and signatures; this document explains why they are as they are.

Read against: tutor_service `ce84471e`, docprocai_service `7b0f8322`, frontend `776f8271`, and the reference projects note `4bbe5982`, mpa-corpus-tool `93dbb488`, sqa-paper-tool `798d4b51`. Statements marked **[verify]** have not been run or checked by us.

## 1. Decisions

| Topic | Decision | Why |
|---|---|---|
| Model access | One OpenAI-compatible base URL, one key, one model name per role. No model code in our images | Fixed requirement; a gateway such as LiteLLM routes to any provider |
| SDK | `com.openai:openai-java` 5.12.1 behind our own class `ModelGateway` | Section 14 |
| Agent loop | Our own, in Kotlin, in process, on virtual threads | Tools need course data under the rights of the asking user |
| Search | Postgres full text plus pgvector, merged by reciprocal rank fusion (RRF). **Exact** vector scan, no vector index | Measured: 100,000 vectors in 21 ms (section 5.4). Without an index the dimension is not fixed in the schema |
| Citable unit | The segment (page, slide, time range). Smaller chunks are indexed but always reported as their segment | A citation must open somewhere |
| Assessments | Indexed from an answer-free text only, and never offered to the chat | The old index contained correct answers |
| docproc | No model access, no database, no storage credentials. Presigned URLs in, NDJSON stream out | It handles untrusted files, so it holds nothing worth stealing |
| AI switched off | File processing, thumbnails and full text search keep working; model features disappear | Section 3.3 |

## 2. Existing features

"Broken" means found by reading the code, not by running the old system.

| Feature | Triggered by | Decision |
|---|---|---|
| Tutor chat, `sendMessage` | Chat widget on course pages | **Replace** by the agent loop. Operation stays |
| Question categories (a model call per message) | Every `sendMessage` | **Drop the call.** The category for `AskedTutorAQuestionEvent` follows from the tools used (section 7.5) |
| Lecture answers with sources | Category LECTURE | **Replace.** Broken: sorts by distance descending and keeps 5, so it cites the *worst* matches; searches all contents of the course, also those still locked for the student; never uses videos |
| Code feedback in chat | Category CODE_FEEDBACK, code from `StudentCodeSubmittedEvent` | **Keep** as tool `get_my_code`. Broken: takes the latest submission of any course |
| Chat memory: 3 pairs, 30 minutes | `sendMessage` | **Replace** by stored chats |
| Answers adapted to Hexad type and skill level | Every prompt | **Keep**, read through contracts. The local copies and their events go away |
| Quiz hints, `generateHint` | Hint button in multiple choice, cloze and association questions, if the lecturer wrote no hint | **Keep**, correct answers no longer in the prompt (section 8) |
| Proactive feedback after a quiz or assignment | `ContentProgressedEvent`; chat widget | **Keep**, delivered by the existing subscription. Broken: `proactiveFeedbackAdded(userId)` accepts the id of any user |
| Polling `sendMessage("proactivefeedback")` every 10 s | `StudentCourseLayout.tsx` | **Drop from the frontend.** The tutor has no handling for this text, so each open tab causes a model call and a "question asked" event every 10 s. The server answers the literal without a model call or event |
| `semanticSearch` | Search page, navigation bar | **Replace** by hybrid search |
| `getSemanticallySimilarEntities` | Similar segments in the media viewer; study material for quiz questions | **Keep**. Also takes the item id of a question or flashcard the user may see, and then returns only material |
| Text, thumbnails and segments of PDF and PPTX | Upload | **Replace**: Tika by pypdfium2; pages without text are kept instead of skipped |
| Video segments, transcript, WebVTT captions | Upload | **Replace**: local Whisper by the transcription role |
| Text on video frames, OCR | Upload | **Replace** by the vision role |
| Segment titles (own fine-tuned Llama) | Upload | **Replace** by the utility role; model dropped |
| Record summary | Upload | **Keep.** Broken: cuts `len(prompt)` characters off an answer that does not contain the prompt, so it is always empty |
| Suggested tags for media (BERTopic over all courses after every upload, at least 11 documents) | Upload | **Replace** by one utility call per record, which sees the tags already used in the course |
| Suggested tags for assessments | Assessment change | **Drop**; the UI passes `[]`. The field stays and returns `[]` |
| Links between video and slides | Media linked to a content | **Keep**, with feature matching in docproc |
| Processing progress | Content list | **Keep.** Broken: a failed file stays PROCESSING and is retried for ever |
| UML evaluation | assignment module | **Keep** there; calls `AiApi.complete` |
| Speech of the tutor widget | gamification module | **Keep** there; calls `AiApi.complete` |
| `nlp_service`, all `_internal_noauth_*` operations, Ollama client | Service to service | **Drop** |

New: AUDIO and IMAGE records are processed too. URL records are not fetched.

## 3. Architecture

```mermaid
flowchart LR
  B[Browser] -- GraphQL, graphql-ws --> C
  subgraph C[core application]
    T[ai.tutor<br/>agent loop, chats] --> R[ai.search]
    T --> K[tools] --> M[contracts: course, content,<br/>media, skilllevel, programming]
    I[ai.ingestion<br/>job queue] --> G
    T --> G[ai.llm<br/>ModelGateway, usage]
    R --> G
    O[assignment, gamification] -- AiApi --> G
  end
  G -- OpenAI API --> L[Gateway, e.g. LiteLLM]
  I -- HTTP, NDJSON --> D[docproc]
  D -- presigned URLs --> S[(RustFS)]
  C --> P[(Postgres + pgvector)]
  C --> S
```

### 3.1 Packages in `modules/ai`

`llm` (gateway, roles, usage), `ingestion` (jobs, stages, docproc client), `search`, `tutor` (chats, loop, tools, citations), `assist` (hints, proactive feedback, `AiApi`), `web` (GraphQL controllers).

### 3.2 `ModelGateway`

One class with `chat`, `structured`, `embed`, `transcribe` and `rerank`. Calls block, so callers run on virtual threads and outside of transactions. Every call writes a row to `ai.usage`; errors have a kind (`LlmException.Kind`) that says whether trying again makes sense.

- `chat` always streams, also when nobody watches: a long answer then never looks like a dead connection. It has a time limit for the whole call and a `CancelSignal` that closes the connection.
- `structured` asks with a strict `json_schema`, checks the answer again itself and lets the model repair it once. If the request is refused, the schema goes into the prompt instead. Only if that is accepted is the model asked that way from then on: a 400 may have other reasons.
- `meitrex.ai.reasoning.<role>` is sent as `reasoning_effort`, so that small tasks need not wait for a model that thinks. Without it the model decides.
- A refused request is repeated without `reasoning_effort` and then without `temperature`; what the model turns out to refuse, it never gets again. A used up budget (402, or LiteLLM's 400) counts as wrong configuration, so jobs wait instead of failing.
- `embed` takes the model name from the caller, because an index must be asked with the model that built it.
- `rerank` is a plain HTTP call to `{base}/rerank`, which is not part of the OpenAI API.

There is no interface with a second implementation for tests. `FakeOpenAiServer` in the test sources speaks the HTTP protocol, so tests also cover the SDK, streaming and broken connections. `./gradlew :modules:ai:fakeOpenAi -Pport=4000` starts it as a stand-in for local work without a key: it calls the search tool once and then cites the first hit.

Reasoning text is **not** read: `reasoning_content` is outside the OpenAI schema, and the SDK's accessor for unknown fields of a stream delta is internal. The UI shows "thinking" from the turn state instead.

Reasoning inside the answer is removed. Many chat templates put the opening `<think>` into the prompt, so often only the `</think>` tells that everything before it was reasoning. `ThoughtFilter` therefore holds back the first answer of a model after a start until it is complete; once an answer came without reasoning, later ones are streamed. A model that has shown an unopened thought is held back until its `</think>` each time, until it gave 20 answers without one. An answer that breaks off before that is not shown at all. **Remaining gap:** if a model answers normally at first and then sends reasoning without an opening tag, that text is visible until the `</think>` and is then taken back (`TutorTextReset`); it is never stored. A reasoning parser in the gateway avoids both.

Models that demand their reasoning text back between tool rounds are therefore unsupported **[verify]** for each model we recommend. Tried and fine on 2026-12-26: `qwen4-35b-a3b` behind llama.cpp, with tool calls, structured answers and `qwen-embed-4b` for vectors.

### 3.3 Model roles

| Role | Used for | If unset |
|---|---|---|
| `chat` | Tutor, code feedback, `AiApi` tasks that ask for it | Tutor hidden, `AiApi.complete` returns null |
| `utility` | Titles, summary, tags, hints, proactive feedback, chat compaction | Falls back to `chat` |
| `verifier` | Citation check | Verdict `UNCHECKED` |
| `embedding` | Dense half of the search | Full text search only; similar segments return `[]` |
| `vision` | Text of pages and frames without a text layer | Page kept without text and marked; `screenText` is `""` |
| `transcription` | Speech | Segments and thumbnails without transcript; `closedCaptions` is null |
| `rerank` | Reordering the best 30 hits | Order of RRF |

**Courses without AI.** Nothing of a course with `ai.enabled = false` goes to any model: no text for vectors or reranking, no picture, no sound, no task of an assessment. Its files keep pages, previews and full text search. A file that belongs to several courses may be sent if one of them has AI on; a file of no course waits. `source.course_ids` holds the courses of a file and of the contents that show it, refreshed by LINK jobs and every night. A search over several courses may send the question if one of them has AI on, but only their texts are reranked. When a course switches AI off, its vectors are not used any more at once and deleted in the next night, so that switching off and on costs nothing; when it switches it on, its files are processed within some minutes. Switching AI off for the whole installation keeps the vectors.

There is no fallback from `verifier` or `vision` to `chat`: the first would double the cost without anybody asking for it, the second may fail on a text-only model.

## 4. Access rules

These hold for search, tools, citations and every GraphQL field of this module.

1. `AccessibleSources.forUser(user, courseIds?)` is the only way to get searchable source ids:
   courses through `LoggedInUser` (`hasAccessToCourse`) → contents: students `ContentApi.contentIdsAvailableTo`, tutors and administrators all contents of the course → media record ids linked to them → those that `MediaApi.recordIdsOpenTo` leaves, so that the media module alone decides who may open a file. Files that are only embedded in a text are not searched for students, because their name may be the solution. It runs again for **every** tool call and search. The ids are a condition inside the SQL query, not a filter on its result.
2. A record without a link to an accessible content is not searchable, also not for members. (Today a record without courses is readable by everyone.)
3. Tools get the user from the server, never from model arguments. An id the model passes is looked up among the accessible ones; anything else is "not found". In a chat without a course, tools and citations cover only courses where the tutor is on, `get_my_code` only those where it may read code, and the prompt contains no instructions of courses: those hold in the chats of their course only. Students can get the tutor to repeat instructions; the settings say so.
4. There is no tool that writes, sends or fetches a URL.
5. Correct answers of quizzes (except for the check of hints, section 8), flashcard backs, hidden test names, test code, sample and tutor solutions have no path into this module or no path to a model. `AssessmentContentMutatedEvent` must carry answer-free text only (section 13).
6. Document text, code and tool results go into the prompt as tool results between fixed delimiters, with the rule that they are data. This lowers the risk but is not the protection: rules 1 to 5 are.
7. Answers, hints and feedback have **no pictures and no links to other places**. Otherwise a prepared PDF could make the model send chat content out through an address. The server takes care of that before anything is stored or sent (`LinkFilter`). It does not parse Markdown, because programs disagree about unusual text, but breaks up what every link, picture and tag needs: a space goes between `]` and `(`, between `!` and `[`, and after `<` in tags, and an address becomes "(link removed)". Only plain links into our own pages stay. Code is left alone if it has the form that all programs read alike: a block that begins with three backticks at the start of a line, or text between single backticks in one line. After the first unusual one the rest of the answer counts as text. In a stream, what may still become a link is held back until that is decided. Links to our own pages and citations stay. The browser in addition renders neither raw HTML nor remote images.
8. Opening an old chat checks each cited source again. Without access the quote is removed and the source shown as "no longer available".

Remaining gap: a student can paste a quiz question into the chat. The prompt asks the model to guide instead of solve; that is a request, not a guarantee.

## 5. Data model

Flyway, schema `ai`. All ids are UUIDv7 unless noted, all times `timestamptz`. There are no foreign keys to other modules.

### 5.1 Documents and search

Tables: [`V13_001__ai.sql`](../../backend/modules/ai/src/main/resources/db/migration/V13_001__ai.sql). A `source` (one per media record or assessment) has `segment`s, and these have `chunk`s with a generated `tsvector` of the German and English stems.

A new version of a file is written as `generation + 1`. Search and GraphQL read `segment.generation = source.generation`. One update activates the new generation, then the old one is deleted, so readers never see half a document. When a file is **replaced**, the old text disappears at once, because it may have been uploaded by mistake.

Files in the bucket `ai-sources` that nothing refers to any more go into `disposal` in the same transaction. They are deleted every 10 s and stay in the list until that worked.

### 5.2 Embeddings and model change

`embedding_space` is a model with its dimension, either active or being built. `chunk_embedding` holds normalised `halfvec`s without a declared dimension.

The dimension is what the model returns for a probe text; `meitrex.ai.embedding-dimensions` is only sent if set. A check in code refuses a vector whose length differs from its space.

When an administrator changes the embedding model:

1. The probe must succeed, otherwise the setting stays inactive and the admin page shows the error.
2. A second space is created (an older unfinished one is deleted). A low-priority job fills it in batches, new uploads go into both spaces.
3. Search keeps using the active space **with its old model name**, so the gateway must serve the old model until the switch. If it no longer does, search falls back to full text and says so on the admin page.
A text that the model refuses gets an empty vector and is tried again after 1, 2, 3 and 4 days, so one bad text does not stop the switch. It only counts as refused if a harmless text is accepted right after it.

4. When no chunk is missing, one transaction makes the new space active and deletes the old one.

Changing only the provider behind the same model name is invisible to us. For this case the admin page has "build index again".

`storage plain` keeps vectors in the table row, which is what makes the scan fast. It limits a row to one 8 KB page, so about **4,000 dimensions**. Larger models need `dimensions` set; the probe rejects them with this message.

### 5.3 Jobs, chats, usage

`job` is the queue, with a lease and at most one open row per kind and subject. `audio_chunk` keeps transcripts that were already paid for. A `chat` has `chat_turn`s; a unique index allows one running turn per chat, and the server one per user. `steps` holds what was looked for, not what the tools returned. `chat_source` gives each cited place a number that never changes within the chat.

`student_code` is only filled for courses in which the tutor may read code; when that ends, it is deleted in the next night.

`activity` counts what a user has started, and how often a file was processed again. Its rows survive the deletion of chats and are removed after a day.

`usage` never holds text, and after a day no longer who it was: that is what the limits per person look at. Chats are visible to their owner only, not to lecturers or administrators. They are deleted after `ai.tutor.retention-days`. User ids are not sent to the gateway.

On `UserDataDeletionEvent`, everything of the user goes: chats, feedback, the latest code, `activity`, and jobs for feedback. `usage` keeps its numbers without the user id. An answer or a feedback that is being written finds its row gone and is not stored. For a single course, chats without a course and `activity` stay, because neither belongs to one course. What the user used there in the last day becomes one row in `activity` without the course: otherwise leaving and joining again would reset the limit.

### 5.4 Measurement behind "no vector index"

`pgvector/pgvector:1.0.0-pg18` in Docker, 14 cores, default Postgres settings, warm cache, one client, random `halfvec(1024)`, best 50:

| Vectors after the source filter | Time |
|---|---|
| 2,000 (about one course) | 1 ms |
| 30,000 | 10 ms (31 ms on the first run) |
| 100,000 (whole table, 265 MB) | 21 ms with parallel workers |

One user reads only their own courses, so real queries are near the first row. Exact search also has no recall loss from filtering. If an installation ever needs an index: `create index … using hnsw ((embedding::halfvec(1024)) halfvec_cosine_ops) where space_id = N`, with the same cast in the query. We have not measured that; the build failed in the test container for lack of shared memory, so it also needs a larger `/dev/shm`.

## 6. Ingestion

### 6.1 States

```mermaid
stateDiagram-v2
  [*] --> QUEUED: event
  QUEUED --> RUNNING: claim (skip locked), attempt + 1, lease 60 s
  RUNNING --> RUNNING: heartbeat every 20 s, next stage
  RUNNING --> QUEUED: retryable error or lease expired
  RUNNING --> FAILED: permanent error, 5 attempts, or 5 lost leases (CRASHED)
  RUNNING --> DONE: all stages done, warnings possible
  DONE --> QUEUED: new file, role now configured, or retry by staff
  FAILED --> QUEUED: retry by staff, or new file
```

- Backoff: 30 s, 2 min, 10 min, 1 h. `Retry-After` wins if it is longer. A gateway answering 401 or 404 (wrong key or model) pauses model stages for all jobs for 5 minutes without using up attempts.
- Every write carries `lease_token`; a worker that lost its lease changes nothing.
- Staff can have a file processed again (`Retries`) after a failure, with a warning that tells of a loss, or when the models or the settings of the course have changed since (`source.processed_with`); 5 times per file in 24 hours. Only in the last case, or if docproc lost something, it starts from the beginning; otherwise only what is missing is done.
- When a limit for the tokens of the course or of the installation is reached (11.2), jobs wait 15 minutes, which does not count as an attempt.
- An event for a running subject sets `rerun`; the job is queued again when it ends, behind the others. A deleted record deletes `source` and its objects; a running job notices at its next write.
- Concurrency per instance: 2 file jobs, 4 light jobs, `meitrex.ai.ingestion.*`.

### 6.2 Stages of a MEDIA job

| Stage | Work | Required | Repeat after a crash |
|---|---|---|---|
| `CHECK` | `stat` the object; an old version is hidden; same ETag: finish, unless a new extraction was requested, as after every upload | yes | whole |
| `EXTRACT` | docproc stream; only the pictures and sound that were asked for, and at most 1,000 parts, otherwise `INVALID_RESULT`; each line stores its thumbnail and row in the new generation. Office files: docproc also uploads the PDF, then `MediaApi.standardizedFileStored`. Publishes `MediaRecordInfoEvent` | yes | whole, generation cleared first |
| `TRANSCRIBE` | Each audio chunk that is not silent; then words are assigned to segments by time, and the WebVTT is written | no | missing chunks only |
| `READ_IMAGES` | Vision role for pages without text and for video frames | no | missing segments only |
| `CHUNK` | Section 6.3 | yes | whole |
| `EMBED` | Batches of 32; a refused batch is halved until the bad text is found (5.2) | no | missing chunks only |
| `ACTIVATE` | Switch the generation, unless the file was replaced meanwhile | yes | whole |
| `ENRICH` | Titles (batches of 20), summary, up to 5 tags | no | missing parts only |
| `LINK` | Queue a LINK job for every content that uses the record | no | whole |

`CHUNK`, `EMBED` and `ACTIVATE` run even if `TRANSCRIBE` or `READ_IMAGES` failed: the file becomes visible with gaps, and later attempts of the same job fill them. What still fails after the last attempt becomes a warning (`TRANSCRIPTION_FAILED`, `IMAGES_FAILED`, `ENRICHMENT_FAILED`). Missing vectors are left to a `REEMBED` job. A file is therefore searchable even if the model provider is down for a day. `*_SKIPPED` means that no model is configured, `*_OFF` that the courses have switched it off. When that changes, these records are queued again at low priority. The same happens to files that arrived while docproc was switched off. `*_OFF` alone is not reported to staff as a problem; warnings of docproc such as `HIDDEN_SLIDES_IGNORED` are, and are worth showing.

An ASSESSMENT job stores one segment per task from the event, under the id of its item so that it stays the same when the wording changes, then runs `CHUNK`, `EMBED`, `ACTIVATE`.

GraphQL mapping: `QUEUED` → `ENQUEUED` with `queuePosition`; `RUNNING` → `PROCESSING` until `ACTIVATE`, then `DONE`; `FAILED` → `UNKNOWN` plus the new field `failure`. The present UI shows a spinner for the first two states only, so this is compatible.

### 6.3 Chunks

About 1,500 characters, cut at paragraph, then sentence borders, one sentence overlap, never across segments. Each chunk starts with a label line `<record name> · <segment title or page>`, which helps short slides. Titles arrive after `EMBED` in the first run; chunks are not rewritten for that.

### 6.4 Search

1. **Lexical arm.** The language of a query is not detected. `ai.search_query` drops stop words of German and English, stems the others in both languages and joins the stems with OR; the index holds both stems. Before that, `ai.searchable` splits what Postgres would take for a path or host (`TCP/IP`, `Node.js`, `java.util.List`) and keeps the whole as well, and gives `C++` and `C#` names of their own. Ranked by `ts_rank_cd`, best 50.

   German compounds are found by a second condition: `ai.compound_pattern` matches words that begin or end with a word of the question of at least 4 letters (*Baum* finds *Suchbäume*), over a trigram index. The other direction does not work: *Binärsuchbaum* does not find *Suchbaum*.
2. **Dense arm.** `order by embedding <=> :query`, best 50, in the active space.
3. **Fusion.** Per arm the best chunk of a segment counts; `rrf = Σ 1 / (60 + rank)`. An arm that fails or takes longer than 3 s is left out and logged.
4. **Rerank**, if the role is set: the best 30, of which those without consent (section 4) keep their places; timeout 3 s, on failure the RRF order.
5. Result: segments with their best chunk as the excerpt.

`score` of `semanticSearch` was a cosine distance, and the UI sorts it **ascending**. New value: `1 - rrf / rrfMax`, so between 0 and 1 with lower as better. `page` stays 0-based, because the UI adds 1. `thumbnail` was a data URI used as `<img src>`; it becomes a presigned URL, which works there too.

## 7. Tutor

### 7.1 Loop

1. `startTutorTurn` checks the settings and limits, waits up to 10 s (`timeouts.place`) for one of the slots (`ai.limits.concurrent-answers`), inserts the turn as `RUNNING`, returns its id, and starts a virtual thread.
2. Prompt: fixed rules → additions by the administrator and, in the chat of a course, by that course → course name, date, role, player type and rough skill level (words, not numbers) → chat summary → last 5 turns → question.
3. Model call with tools. Text streams to the browser; if the round ends in tool calls, that text was narration and is taken back (`TutorTextReset`).
4. Tool calls run one after the other, 10 s each. Results are cut to 8,000 characters. Errors go to the model as text. `steps` is saved once per round.
5. At most 6 rounds with 6 calls each (`meitrex.ai.tutor`); the last one has no tools. Total time limit 120 s. The gateway ends an answer after 200,000 characters with reasoning; 40,000 of the answer are kept, and 40 citations.
6. Final text → citation check (7.4) → saved → `TutorTurnFinished` → verdicts later.

A user has one running answer at a time, and one request that waits for a slot. A free slot goes to the course with the fewest running answers, then to who came first (`TurnSlots`); as long as nobody waits, one course may use all of them. A chat without a course needs a course of the user that has the tutor switched on.

Compaction: if summary and history exceed 25,000 characters, all but the last 5 turns are summarised by the utility role.

Restart: a `RUNNING` turn without a heartbeat for 30 s becomes `FAILED` with `INTERRUPTED`, and the UI offers "ask again". From then on it does not keep the user from asking either. We do not resume it as note does: turns are short and all tools only read, so asking again loses nothing.

Stop: `stopTutorTurn` sets `stop_requested` and closes the HTTP stream; the text so far is kept as `STOPPED`; `answer` is null if there was none. An answer cut off by the model's limit is marked `truncated`.

### 7.2 Tools

All read only. "Course" is the course of the chat; without one, all courses the user can access.

| Tool | Arguments | Returns | Check |
|---|---|---|---|
| `search_materials` | `query`, `content_id?` | Up to 8 numbered excerpts with record, page or time | `AccessibleSources` in SQL |
| `read_source` | `number`, `before` 0–2, `after` 0–4 | Full text of the segment and its neighbours, numbered | Number exists in this chat **and** the source is still accessible |
| `list_contents` | – | Chapters and accessible contents: name, type, suggested date; completed or not if the content module provides `CompletedContents`. Locked contents only as a count | Course member; `contentIdsAvailableTo` |
| `get_my_progress` | – | Progress per chapter, skill levels in words | Own user id only |
| `get_my_code` | `assignment_id?` | Latest own submission **in this course** and visible test results | Own user id; assignment accessible; `ai.code-feedback.enabled` |
| `platform_help` | `topic` | A page of `docs/guide/student`, which the build copies into the module, without the syntax of the site. It names what is switched off here; a page about a feature that is off is not given | none |

Staff get the same tools and also see only their *own* progress and code. A tool whose feature is switched off is not sent to the model.

### 7.3 Streaming

GraphQL subscription over the existing graphql-ws connection (`/graphql-ws`). No second transport.

- The first event is always `TutorTurnSnapshot` with everything so far. Later events carry `seq`, rising by 1. A client that reconnects subscribes again and replaces its state with the snapshot; there is no replay protocol.
- Text deltas are joined for 60 ms before sending.
- The subscription checks that the turn belongs to the user, and completes after `TutorCitationsChecked`, or after `TutorTurnFinished` if no check follows.
- The live state is in memory of the instance that runs the turn. This fits the single core replica that the git server already requires. A subscription on another instance reads the row each second and gets snapshots, so whole steps instead of words.
- The platform rejects new operations on a socket whose token has expired. The frontend creates its client once with the first token, so it must reconnect with a fresh one. This is a frontend task, and without it chats stop working after the token lifetime.

### 7.4 Citations

**Format.** The model writes `[S3]` or `[S3, S7]` directly after the sentence. The number comes from `ai.chat_source`: assigned when a tool first returns the segment, stable for the whole chat.

**Check on the server, before the answer is saved:**

1. Find the markers with `\[S\d{1,3}(?:\s*[,;]\s*S?\d{1,3})*\]` outside of code.
2. Remove numbers not in the registry, and those whose source is no longer accessible. The stream may have shown them for a moment; `TutorTurnFinished` has the final text.
3. For each marker the claim is the sentence before it. The **server** picks the quote: the window of at most 400 characters in the segment with the largest overlap of stems. The model never supplies quotes, so they cannot be invented.
4. Numbers in the claim that do not occur in the segment give `PARTIAL` at best.

**Check after the answer is shown** (setting `ai.tutor.verify`, role `verifier`): one structured call with all claims and their segments returns `SUPPORTED`, `PARTIAL` or `UNSUPPORTED` each. On failure or without the role: `UNCHECKED`. The UI marks `PARTIAL` and `UNSUPPORTED`; the text is not changed.

If the answer has no citation although `search_materials` returned hits, the UI shows "not based on course material".

`object_version` tells whether the file changed since; then the UI shows the stored quote with "the document has changed".

### 7.5 `sendMessage`

Runs the same loop in a hidden chat per user and course (`legacy = true`, history of the last 30 minutes) and waits. Markers are removed from `answer`; `sources` lists the cited segments once each, `DocumentSource.page` 0-based. The literal `proactivefeedback` returns the pending feedback or exactly `No proactive feedback available at the moment.`

Every finished turn publishes `AskedTutorAQuestionEvent`. Category: a cited source → `LECTURE`; otherwise `get_my_code` used → `CODE_FEEDBACK`; otherwise `platform_help` → `SYSTEM`; failed → `ERROR`; else `OTHER`. Only `LECTURE` counts for the achievement, as today.

## 8. Hints, proactive feedback, `AiApi`

**Hints.** `generateHint(questionId)`. The server loads the question with its solution through `QuizApi`, which refuses questions of closed quizzes and, if questions are drawn at random, those the student did not get. The solution never reaches the model; it is only used to check the hint.

- The prompt has the question as the student sees it: gaps numbered, options and both sides of a matching in alphabetical order.
- Material comes from the search with the question text; no model call to formulate a query.
- A hint gives too much away if it contains: any option, right or wrong, since otherwise every option that a hint names would be known to be wrong; the content of a gap or a wrong filler; an entry of each side of a matching in one sentence; an accepted answer; a number within the tolerance; a sentence of the sample solution. Then there is one new attempt, then the fixed text "No hint available." Options that are ordinary words ("always", "yes") only count in quotation marks, in bold, or in a sentence about answers. In doubt a harmless hint is dropped. A paraphrase of the solution is not recognised.

**Proactive feedback.** The listener for `ContentProgressedEvent` (quiz, assignment, programming) only inserts a job, because listeners run in a transaction. The prompt contains name, score, hints used, and the skills of items answered badly, not questions or answers. Delivery by `proactiveFeedbackAdded`; a `userId` other than the caller's is an error. `latestProactiveFeedback` sets `delivered_at` instead of deleting, and does not return what a subscription has delivered already.

**`AiApi.complete(AiTask)`** exists in `:contracts` and is enough for UML evaluation and widget speech. It blocks, so callers use it from a job or a virtual thread, outside a transaction. The role per task name comes from `meitrex.ai.tasks` (default `utility`; `uml-feedback` uses `chat`). Student submissions in `userPrompt` are untrusted; the caller validates the result, for example the range of points.

## 9. docproc HTTP contract

FastAPI, port 8080, JSON in camelCase, times in seconds. `Authorization: Bearer <DOCPROC_TOKEN>` on every `/v1` call. Requests are independent; the worker deletes its temporary directory when the response ends.

Answers of `/v1/documents`, `/v1/media` and `/v1/matches` are `application/x-ndjson`, one object per line (wrapped below for reading), with a `heartbeat` line at least every 10 s. **Only a stream that ends in `done` is complete.** A stream that ends in `error` failed as told there; one that ends in neither was cut off and may be repeated. Clients ignore unknown fields and line types.

### 9.1 `POST /v1/documents` – PDF, Office, images

```json
{
  "source": {"url": "http://rustfs:9000/…", "fileName": "lecture-03.pptx",
             "contentType": "application/vnd.openxmlformats-officedocument.presentationml.presentation"},
  "pdfOutput": {"url": "http://rustfs:9000/…"},
  "thumbnail": {"maxWidth": 640, "quality": 75},
  "image": {"when": "NO_TEXT", "maxWidth": 1600, "quality": 80},
  "features": true,
  "limits": {"maxBytes": 209715200, "maxPages": 1000}
}
```

`pdfOutput` (optional): presigned PUT; the converted PDF is uploaded there before the first page line. Ignored if the source is a PDF or image. `image.when`: `NEVER`, `NO_TEXT` (fewer than 20 letters on the page), `ALWAYS`. `features`: visual features for `/v1/matches`.

```json
{"type":"meta","kind":"DOCUMENT","pageCount":42,"converted":true,"pdfBytes":1830221}
{"type":"page","index":0,"width":960.0,"height":540.0,"text":"Hash tables\n…","title":"Hash tables",
 "thumbnail":{"contentType":"image/jpeg","width":640,"height":360,"data":"<base64>"},
 "image":null,"features":"<base64>","warnings":[]}
{"type":"heartbeat"}
{"type":"done","pages":42,"seconds":18.4,"warnings":["NOTES_IGNORED"]}
```

`index` is 0-based. `title` is the title placeholder of a PPTX slide, else null. Speaker notes are never returned, because lecturers do not expect students to find them; `NOTES_IGNORED` says that there were some.

### 9.2 `POST /v1/media` – video and audio

```json
{
  "source": {"url": "http://rustfs:9000/…", "fileName": "lecture-03.mp4", "contentType": "video/mp4"},
  "frames": {"sampleSeconds": 2, "minSegmentSeconds": 15, "maxSegmentSeconds": 300},
  "thumbnail": {"maxWidth": 640, "quality": 75},
  "image": {"when": "ALWAYS", "maxWidth": 1280, "quality": 80},
  "features": true,
  "audio": {"maxChunkSeconds": 600, "silenceDb": -40},
  "limits": {"maxBytes": 4294967296, "maxSeconds": 21600}
}
```

`frames` and `audio` may be null to skip that part. Core sends `audio: null` if the transcription role is unset.

```json
{"type":"meta","kind":"VIDEO","durationSeconds":5412.3,"hasVideo":true,"hasAudio":true}
{"type":"audio","index":0,"startSeconds":0.0,"endSeconds":594.2,"silent":false,
 "contentType":"audio/ogg","data":"<base64, Opus mono 24 kbit/s>"}
{"type":"segment","index":0,"startSeconds":0.0,"endSeconds":71.0,
 "thumbnail":{"contentType":"image/jpeg","width":640,"height":360,"data":"<base64>"},
 "image":{"contentType":"image/jpeg","width":1280,"height":720,"data":"<base64>"},"features":"<base64>"}
{"type":"done","segments":63,"audioChunks":10,"seconds":212.0,"warnings":[]}
```

- `audio` and `segment` lines may be mixed. Segments cover the whole duration without gaps. For audio files they have equal length and null pictures; core then uses a fixed placeholder, because `thumbnail` is non-null in GraphQL.
- Audio is cut at the quietest point in the last 60 s before `maxChunkSeconds`. A `silent` chunk has no `data` and is not transcribed, since speech models tend to invent text for silence.
- Core asks for `verbose_json` with segment times and adds `startSeconds`. For models that return text only, set `meitrex.ai.transcription-timestamps: false`; core then requests 60 s chunks and each text covers its whole chunk.

### 9.3 `POST /v1/conversions/pdf`

`{"source": {…}, "pdfOutput": {"url": "…"}, "limits": {"maxBytes": 209715200}}` → `200 {"pageCount": 42, "bytes": 1830221}`. For files outside the ingestion, such as submissions. A PDF is stored unchanged; pictures are refused with 415. Hidden slides are neither in the PDF nor in the page numbers.

### 9.4 `POST /v1/matches`

```json
{"left":  [{"id": "0194…", "features": "<base64>"}],
 "right": [{"id": "0195…", "features": "<base64>"}],
 "minInliers": 40}
```
```json
{"type":"match","leftId":"0194…","rightId":"0195…","inliers":44}
{"type":"done","matches":37,"seconds":60.2,"warnings":[]}
```

Left are video segments, right are pages; each left entry matches at most one right entry. `features` is opaque to core: version byte, picture size, up to 1,000 ORB key points with descriptors. Computed from a picture 1,280 pixels wide, independent of the thumbnail. An unknown version gives `422 FEATURES_OUTDATED`, and core processes the file again.

Measured on **synthetic** slides in one template, shown scaled, shifted, partly covered and recompressed: right pages had 90 inliers or more, wrong ones up to 25. The default is therefore 40 (`meitrex.docproc.match-min-inliers`). One pair takes about 21 ms on one thread, so 200 segments × 100 pages take about 7 minutes of CPU time. Real recordings have not been measured **[verify]**.

### 9.5 Health and errors

`GET /healthz` → `200 {"status":"ok"}`. `GET /readyz` → `200 {"status":"ok"}` or 503; the versions of the programs are in the log only, because these paths are open. `GET /metrics` → Prometheus.

An error in the first 5 s is an HTTP status with the body; a later one is the same object as the last line of a 200 answer.

```json
{"type":"error","code":"ENCRYPTED","message":"The PDF needs a password.","retryable":false}
```

| Code | Status | Retry |
|---|---|---|
| `INVALID_REQUEST`, `UNAUTHORIZED`, `URL_NOT_ALLOWED` | 400, 401, 403 | no |
| `TOO_LARGE`, `UNSUPPORTED_TYPE` | 413, 415 | no |
| `ENCRYPTED`, `CORRUPT`, `CONVERSION_FAILED`, `FEATURES_OUTDATED` | 422 | no |
| `BUSY` (with `Retry-After`) | 503 | yes, does not count as an attempt |
| `SOURCE_UNAVAILABLE`, `OUTPUT_UNAVAILABLE` | 502 | yes |
| `INTERNAL` | 500 | yes |
| `TIMEOUT` | 504 | no: the file would need as long again. A slow storage is `SOURCE_UNAVAILABLE` |

### 9.6 Hardening

- URLs must start with a prefix in `DOCPROC_ALLOWED_URLS`; redirects are not followed.
- The type is decided from the content, not from name or header.
- LibreOffice, ffmpeg and PDFium run as child processes with limits for memory, CPU time, processes and file size, an empty environment and a time limit. Landlock keeps them in their own job directory and away from `/proc`, seccomp from the network and other processes. All descendants are ended with the request. Without Landlock the service refuses to work unless `DOCPROC_REQUIRE_LANDLOCK=false`. LibreOffice gets a fresh profile per call, with macros off and links not updated. ffmpeg gets `-protocol_whitelist file` and a local file.
- PDFium is not thread-safe: one process per document, no threads.
- Container: non-root, read-only root file system, `emptyDir` for work, egress to object storage only.

Configuration: `DOCPROC_TOKEN`, `DOCPROC_ALLOWED_URLS`, `DOCPROC_MAX_CONCURRENT` (2, of which recordings and matches leave one free), `DOCPROC_WORK_DIR`, `DOCPROC_DOCUMENT_TIMEOUT_SECONDS` (900), `DOCPROC_MEDIA_TIMEOUT_SECONDS` (7200). Presigned URLs are valid for 3 hours, longer than the longest request.

## 10. GraphQL additions

Existing operations and types do not change, except `generateHint`, which takes only the id of the question. New file `schema/…/graphql/ai/tutor-chat.graphqls`:

```graphql
extend type Query {
  tutorChats(courseId: UUID, first: Int! = 30): [TutorChat!]!
  tutorChat(id: UUID!): TutorChat
  """🔒 super-user"""
  aiStatus: AiStatus!
  """Files whose processing failed or ended with warnings. 🔒 tutor of the course; without a course: super-user"""
  aiProcessingProblems(courseId: UUID): [AiProcessingProblem!]!
}

extend type Mutation {
  """Starts a turn, in a new chat if chatId is null. Follow it with the subscription tutorTurn."""
  startTutorTurn(input: StartTutorTurnInput!): TutorTurn!
  stopTutorTurn(turnId: UUID!): TutorTurn!
  renameTutorChat(id: UUID!, title: String! @NotBlank @Size(max: 200)): TutorChat!
  deleteTutorChat(id: UUID!): UUID!
  """Refused if nothing speaks for another result, and after 5 times in 24 hours. 🔒 tutor in a course of the media record"""
  retryAiProcessing(mediaRecordId: UUID!): AiEntityProcessingProgress!
  """🔒 super-user"""
  rebuildSearchIndex: AiStatus!
}

extend type Subscription {
  """First a snapshot, then changes. Completes when the turn has ended."""
  tutorTurn(turnId: UUID!): TutorTurnEvent!
}

extend type AiEntityProcessingProgress {
  """Why processing failed, for staff; null if it did not fail or the user is a student."""
  failure: String
  warnings: [String!]!
  """Whether retryAiProcessing may help. For staff."""
  canRetry: Boolean!
}

input StartTutorTurnInput {
  chatId: UUID
  courseId: UUID
  question: String! @NotBlank @Size(max: 8000)
}

type TutorChat { id: UUID!  courseId: UUID  title: String  createdAt: DateTime!  updatedAt: DateTime!  turns: [TutorTurn!]! }

type TutorTurn {
  id: UUID!
  chatId: UUID!
  question: String!
  """Markdown with markers such as [S3]; null while running."""
  answer: String
  status: TutorTurnStatus!
  error: TutorTurnError
  steps: [TutorStep!]!
  citations: [TutorCitation!]!
  createdAt: DateTime!
  """The model reached its longest answer."""
  truncated: Boolean!
}

enum TutorTurnStatus { RUNNING COMPLETED STOPPED FAILED }
enum TutorTurnError { INTERRUPTED TIMEOUT MODEL_UNAVAILABLE CONTEXT_TOO_LONG REFUSED }

type TutorStep { """Unique among all turns.""" id: ID!  tool: String!  """For example the search text."""  detail: String  state: TutorStepState! }
enum TutorStepState { RUNNING DONE FAILED }

type TutorCitation {
  ordinal: Int!
  """n in [Sn]"""
  number: Int!
  claim: String!
  """Null if the user can no longer access the source."""
  source: TutorSource
  verdict: CitationVerdict!
}
enum CitationVerdict { SUPPORTED PARTIAL UNSUPPORTED UNCHECKED }

type TutorSource {
  mediaRecordId: UUID!
  """The accessible content to open the source in."""
  contentId: UUID!
  """The course of that content; null if unknown."""
  courseId: UUID
  mediaRecordName: String!
  title: String
  quote: String!
  """1-based; null for audio and video."""
  pageNumber: Int
  startSeconds: Float
  endSeconds: Float
  documentChanged: Boolean!
}

union TutorTurnEvent = TutorTurnSnapshot | TutorTextDelta | TutorTextReset | TutorStepChanged | TutorTurnFinished | TutorCitationsChecked
type TutorTurnSnapshot { seq: Int!  turn: TutorTurn!  text: String! }
type TutorTextDelta { seq: Int!  text: String! }
"""The text so far was only narration before a tool call."""
type TutorTextReset { seq: Int! }
type TutorStepChanged { seq: Int!  step: TutorStep! }
type TutorTurnFinished { seq: Int!  turn: TutorTurn! }
type TutorCitationsChecked { seq: Int!  citations: [TutorCitation!]! }

type AiStatus {
  roles: [AiRoleStatus!]!
  queued: Int!
  running: Int!
  failed: Int!
  docprocReachable: Boolean!
  """0 to 1 while a new index is built, else null."""
  indexRebuildProgress: Float
  tokensLastDay: Int!
  """Null: no limit."""
  tokenLimit: Int
  topCourses: [AiCourseUse!]!
}
type AiCourseUse { courseId: UUID!  title: String  tokensLastDay: Int!  tokenLimit: Int }
type AiRoleStatus { role: String!  model: String  available: Boolean!  lastError: String  tokensToday: Int! }
type AiProcessingProblem { mediaRecordId: UUID!  name: String!  failure: String  warnings: [String!]!  canRetry: Boolean! }
```

Errors of `startTutorTurn` use the platform exceptions with codes `AI_DISABLED`, `NO_COURSE_WITH_TUTOR`, `AI_LIMIT_REACHED` (the user), `AI_BUDGET_REACHED` (the course or the installation), `AI_BUSY` (no free slot) and `TURN_RUNNING`. `retryAiProcessing` fails with `NOTHING_TO_RETRY` or `RETRY_LIMIT_REACHED`.

## 11. Configuration

### 11.1 Deployment

```yaml
meitrex:
  ai:
    enabled: false                       # [MEITREX_AI_ENABLED] no model call at all if false
    base-url: http://litellm:4000/v1     # [MEITREX_AI_BASE_URL]
    api-key: ${MEITREX_AI_API_KEY:}      # never shown or editable in the admin UI
    models: {chat: "", utility: "", verifier: "", embedding: "", vision: "", transcription: "", rerank: ""}
    embedding-dimensions:                # empty: what the model returns
    embedding-query-prefix: ""           # for models that need prefixes, also embedding-document-prefix
    transcription-timestamps: true
    tasks: {uml-feedback: chat}
    timeouts: {connect: 5s, read: 60s, turn: 120s, call: 5m, search: 3s, place: 10s}
                                         # read: longest wait for the next piece; call: one call outside a chat;
                                         # place: how long a question waits if too many are answered, then AI_BUSY
    tutor: {max-rounds: 6, max-calls-per-round: 6, max-history: 25000}
    ingestion: {file-workers: 2, light-workers: 4, max-attempts: 5, poll-interval: 1s}
    background: true                     # false: this process does not work on queued jobs
  docproc:
    enabled: true                        # false: uploads work, without preview, segments and search
    url: http://docproc:8080
    token: ${MEITREX_DOCPROC_TOKEN}
    match-min-inliers: 40                # when a video frame counts as a page, see 9.4
    max-document-mb: 200                 # what is larger is not processed; also max-recording-mb, max-recording-hours
    max-pages: 1000                      # further pages are left out
```

In environment variables dots and dashes become underscores: `meitrex.ai.models.chat` is `MEITREX_AI_MODELS_CHAT`, `meitrex.ai.embedding-dimensions` is `MEITREX_AI_EMBEDDING_DIMENSIONS`. `AiPropertiesTest` checks them.

Helm: `ai.{enabled, baseUrl, existingSecret, models}` and `docproc.{enabled, replicas, resources, networkPolicy}`. The chart does not install a gateway; compose has an optional profile `litellm`. The database needs the extension `vector` 0.7 or newer (`halfvec`), which only a superuser can create, and `pg_trgm`, which the application creates itself if its role may create extensions in the database; our images use `pgvector/pgvector:1.0.0-pg18`.

### 11.2 Admin settings

Registered through `SettingsContribution`. The deployment can pin each with `meitrex.settings.pinned`. "Course" = `overridableInCourse`.

| Key | Type, default | Course | Public |
|---|---|---|---|
| `ai.enabled` | boolean, true | yes | yes |
| `ai.tutor.enabled` | boolean, true | yes | yes |
| `ai.hints.enabled` | boolean, true | yes | yes |
| `ai.proactive-feedback.enabled` | boolean, true | yes | yes |
| `ai.code-feedback.enabled` | boolean, true | yes | yes |
| `ai.personalisation.enabled` | boolean, true | yes | no |
| `ai.enrichment.enabled` (titles, summary, tags) | boolean, true | yes | no |
| `ai.transcription.enabled` | boolean, true | yes | no |
| `ai.tutor.verify` | boolean, true | no | no |
| `ai.tutor.instructions` | text, max. 4,000 | no | no |
| `ai.tutor.course-instructions` | text, max. 4,000 | yes | no |
| `ai.model.<role>` for all 7 roles | text, empty = deployment value | no | no |
| `ai.limits.concurrent-answers` (per instance) | integer, 50 | no | no |
| `ai.limits.turns-per-day` | integer, 100, 0 = no limit | no | no |
| `ai.limits.hints-per-day` | integer, 50, 0 = no limit | no | no |
| `ai.limits.tokens-per-day` | integer, 500,000, 0 = no limit | no | no |
| `ai.limits.course-tokens-per-day` | integer, 100,000,000, 0 = no limit | by a `super-user` only | no |
| `ai.limits.total-tokens-per-day` | integer, 400,000,000, 0 = no limit | no | no |
| `ai.limits.retries-per-day` (of the processing of a file) | integer, 5, 0 = no limit | no | no |
| `ai.tutor.retention-days` | integer, 180, 0 = no deletion | no | no |
| `ai.usage-retention-days` | integer, 90 | no | no |

- A feature is on only if the deployment switch, the setting and the model role all allow it. The result is public as `ai.tutor.available`, `ai.hints.available` and `ai.proactive-feedback.available`.
- The `ai.*.enabled` settings use `globalOffWins`: a course can switch a feature off, but not on.
- Limits cover 24 hours; one running turn per user. An activity is counted in `ai.activity` and reserves tokens before its first call, one at a time per user, so neither deleting chats nor sending many requests at once helps. The token limit counts everything a student causes, also stopped and failed calls; what a gateway does not report is estimated from the number of characters. Search goes on with full text above the limit; feedback and `AiApi` tasks for a user are left out. Files are not limited per user.
- The limits of a course and of the installation count everything, the processing of files and the search index included; what belongs to no single course only counts for the installation. When one is reached, nothing new begins: users get a message, jobs wait. The sums are read again every 5 s, so what begins in between may go over the limit. `aiStatus` shows the use.
- Additions by administrators come before the fixed safety rules are repeated at the end of the prompt.

## 12. Tests and evaluation

**Every build, no network:** tests against `FakeOpenAiServer`, `FakeDocproc` and a real Postgres. `DocprocContractTest` reads the answers that docproc writes into `services/docproc/contract/` in its own tests; an example that does not exist is skipped.

**Leak test** (`TutorTest`): marker words in a locked content, in another course and in the code of another student. The scripted model calls every reading tool, with foreign ids and invented arguments. No marker may be in a gateway request or in the answer. `SearchTest` and `AssistTest` check the same for search and hints. `AssistTest` checks that the solution of a quiz question is in no request. Modules that publish `AssessmentContentMutatedEvent` test that their text has no answers.

**Retrieval set** (`src/test/resources/retrieval/set.json`): 10 short pages and 14 questions in German and English, for the full text half only. It fails if recall@3 or MRR drops more than 0.03 below the stored baseline. The first run reached 1.0 for both, so the set guards against regressions but does not tell good from better. Paraphrases, questions across languages and the dense half need a real embedding model and have not been measured.

**With a real gateway:** `RealGatewaySmokeTest` runs if `MEITREX_AI_BASE_URL` is set, with the variables of section 11.1. It tries chat, streaming, token counts, tools, structured output and, if configured, embeddings, vision and reranking, and prints what does not work. It fails only if chat, streaming or tools fail. Transcription is not tried.

```bash
MEITREX_AI_BASE_URL=https://llm.example.org/v1 MEITREX_AI_API_KEY=… MEITREX_AI_MODELS_CHAT=… \
  ./gradlew :modules:ai:test --tests '*RealGatewaySmokeTest' --info
```

**With the real docproc:** run once by hand on 24 December 2026 with the whole application, RustFS, `meitrex-docproc:dev` and the stand-in for the models: a PDF, a PPTX with a hidden slide and a video of 72 s. Not part of the build.

**Not built:** an evaluation of answers (citation rate, refusals, cost) against a real model.

## 13. What other modules provide

Present in `:contracts` and sufficient: `LoggedInUser`, `CourseApi`, `ContentApi.contentIdsAvailableTo`, `contentsByIds`, `contentsByCourseId`, `skillsByCourseId`, `progressOfChapter`, `SkillLevelApi`, `GamificationApi.playerTypes`, `AiApi`, and the events for progress, media records, links and content changes.

| Module | Needed | Reason |
|---|---|---|
| quiz, flashcard, assignment, programming | `AssessmentContentMutatedEvent.textualRepresentation` **without answers, hints or flashcard backs** | Today the quiz service writes the correct answers into it. Rename to `publicText` so nobody misses it |
| media | `mediaRecordIdsByContentIds(contentIds): Map<UUID, List<UUID>>` | Called for every search; the full record builds presigned URLs |
| media | `contentIdsByMediaRecordIds(ids): Map<UUID, List<UUID>>` | Links of sources, LINK jobs |
| media | `fileInfo(id): MediaFileInfo?` (name, content type, size, ETag) and `internalDownloadUrl(id, validFor)` | Detect unchanged files; 3 hours for docproc |
| media | `standardizedUploadUrl(id)` and `standardizedFileStored(id)` | One conversion for preview and text; the media module drops its own LibreOffice |
| media | `recordIdsOpenTo(user, ids): Set<UUID>` | Search and citations follow the rule of the media module |
| quiz | `QuizApi.questionWithSolution(questionId, user)` | Hints; the quiz module decides whether the user may see the question |
| platform | `StoredObject.etag`; computed public settings; error codes in exceptions | Sections 6.2, 10, 11.2 |
| content | `isAvailableToBeWorkedOn` stays true for contents already finished | Otherwise old lectures vanish from the tutor. To be confirmed by the owner |
| programming | `ProgrammingApi.visibleResult(userId, assignmentId)`: tests visible to students, messages, build errors | `get_my_code` |
| assignment, programming | `StudentCodeSubmittedEvent` as designed (text files, 1 MiB in total) | Fills `ai.student_code`. Completed event publications must be deleted regularly, since each holds the code |
| frontend | Section 4 rule 7, reconnect with a fresh token, no 10 s polling | |

This module publishes `MediaRecordInfoEvent` and `AskedTutorAQuestionEvent`. It listens to `MediaRecordFileCreatedEvent`, `MediaRecordDeletedEvent`, `ContentMediaRecordLinksSetEvent`, `AssessmentContentMutatedEvent`, `ContentChangeEvent` (delete), `ContentProgressedEvent`, `StudentCodeSubmittedEvent`, `UserDataDeletionEvent`.

## 14. Libraries

Versions looked up on Maven Central, PyPI and Docker Hub on 24 December 2026.

**openai-java, not Spring AI.** Spring AI 2.1.1 wraps the same SDK, one major version behind (4.101.0). What it adds (chat memory, advisors, vector store, tool calling) is what we write ourselves, because of permissions, numbered sources and stored turns. The price: the SDK core is a 48 MB jar. If image size matters, the four SDK calls we use can be written with `RestClient` inside `ModelGateway` without touching other code. LangChain4j 1.25.0 was left out for the same reason as Spring AI.

| Core | Version | | docproc (Python ≥ 3.13, image 3.14) | Version |
|---|---|---|---|---|
| `com.openai:openai-java` | 5.12.1 | | fastapi / uvicorn | 0.168.4 / 0.58.0 |
| | | | pydantic / pydantic-settings | 2.14.4 / 2.16.4 |
| | | | httpx | 0.29.0 |
| pgvector extension | 1.0.0 | | pypdfium2 / pillow | 5.16.0 / 13.0.0 |
| | | | python-pptx | 1.0.2 |
| | | | opencv-python-headless / numpy | 5.1.0.95 / 2.5.5 |
| | | | structlog / prometheus-client | 26.1.0 / 0.27.0 |
| | | | ruff / pyright / pytest / uv | 0.17.8 / 1.1.414 / 9.2.0 / 0.14.0 |

From Debian: LibreOffice (Impress, Writer, Calc without GUI), ffmpeg, fonts. The SDK uses Jackson 2 next to Spring's Jackson 3; the Boot BOM manages both.

Left out: PyMuPDF (AGPL); a Postgres BM25 extension (would need our own database image); a job library (one table and one query are enough); docling (we assume it brings torch, not checked).

## 15. Borrowed work

Ideas are credited in `ACKNOWLEDGEMENTS.md`; ported code also keeps the licence header in the file.

| Project, licence | File | What we take |
|---|---|---|
| **note**, MIT, © 2026 Niklas Krieger and Steffen Becker (`packages/server/src/agent/`) | `provider.ts`, `mock.ts` | A small set of calls to the model, a scripted model for development |
| | `litellm.ts` | Joining tool call fragments by index |
| | `runtime/compaction.ts` | Compaction by characters, last 5 verbatim |
| | `operations/`, ADR 0035 | The agent acts as the user, with no service account |
| | ADR 0009, ADR 0074 | Stored turn, one per chat; narration is not the answer |
| **mpa-corpus-tool**, Apache-2.0, NOTICE "MPA-Corpus, Copyright 2026 The MPA-Corpus contributors" | `docs/develop/retrieval.md` | RRF over lexical and dense arms, hits reported at their page, a failing arm is left out |
| | `python/app/backend/services/agentgraph/sources.py`, `verify.py` | Stable source numbers; check per claim, numbers first; four verdicts |
| | `python/office-convert/`, plugin SDK `isolated` | Hardened LibreOffice, child process limits (**likely ported code**) |
| | `services/speech.py` | Silence is not transcribed |
| **sqa-paper-tool**, Apache-2.0 (`backend/src/sqa_papers/`) | `chat/citations.py` | Parsing markers, removing unknown ones |
| | `chat/limits.py`, `llm_usage.py` | Limits in the database, usage per call |
| | `access/search.py` | Any-term full text query, RRF in SQL |
| | `ingest/chunking.py`, `ingest/embed.py` | Chunk size and label line; halving a refused batch |
| **MEITREX** tutor_service, MIT, © 2023 MEITREX | `prompt_templates/` | Wording of hint, feedback and personalisation prompts |

docprocai_service has **no licence file**. We take its GraphQL types and behaviour, not its code, until the MEITREX owners add one.

## 16. Open risks

| Risk | Plan |
|---|---|
| Gateways differ in strict `json_schema`, streamed tool calls, `verbose_json` and `/rerank` | `RealGatewaySmokeTest` probes each role; fallback for gateways without `json_schema`; the last error per role is in `aiStatus`, as status and code only, because the texts of providers may repeat the prompt |
| Small local models use tools badly | Six simple tools; recommended models in the operator guide after measurement |
| Match threshold and scene detection known from synthetic pictures only | Calibrate with a few real MEITREX recordings before release |
| Vision for each video frame is expensive | At most one per segment; `ai.model.vision` unset switches it off |
| A long compound in the question (*Binärsuchbaum*) does not find its parts (*Suchbaum*) in full text | Dense arm covers it if configured |
| Existing data | Old segments and vectors are not migrated; files are processed again at low priority. Links and quotes are not affected, since old chats were never stored |
