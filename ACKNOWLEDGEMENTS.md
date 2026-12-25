# Acknowledgements

MEITREX is under the [MIT licence](LICENSE). It continues earlier work, takes ideas and some code from other projects, and
runs with software of many others. Licences were read at their source in December 2026; versions are in the lock files.

## The original MEITREX

This repository is a new start of [MEITREX](https://github.com/MEITREX), created at the University of Stuttgart. Its ideas,
GraphQL API, web application and much of its behaviour come from these repositories (MIT, Copyright (c) 2023 MEITREX, unless
noted):

course_service, content_service, media_service, quiz_service, flashcard_service, assignment_service, skilllevel_service,
reward_service, gamification_service, user_service, notification_service, tutor_service, graphql_gateway, common,
common_test, template_microservice, backend, frontend, wiki; nlp_service (Copyright (c) 2025 MEITREX); infrastructure
(Copyright (c) 2023 IT-REX).

docprocai_service has no licence file. We kept its behaviour and API and wrote the code anew.

## Models for parts of this platform

| Project | Licence | What we took |
|---|---|---|
| [Artemis](https://github.com/ls1intum/Artemis), Technical University of Munich | MIT, Copyright (c) 2026 TUM Applied Education Technologies | Model for the integrated git server and automatic grading: repositories per student, checks before a push, build agents, split build pods. One function is adapted, see below |
| [note](https://github.com/iste-sqa/note) | MIT, Copyright (c) 2026 Niklas Krieger and Steffen Becker | Ideas for the tutor: a small set of model calls with a scripted model for development, joining fragments of tool calls, shortening long chats, stored turns with one running per chat, acting with the rights of the user |
| [mpa-corpus-tool](https://github.com/mpa-stuttgart/mpa-corpus-tool) | Apache-2.0, "MPA-Corpus, Copyright 2026 The MPA-Corpus contributors" | Ideas for search that joins words and meaning and reports the page, for stable source numbers and the check of each claim, for silence in recordings; code for document conversion, see below |
| [sqa-paper-tool](https://github.com/nk-coding/sqa-paper-tool) | Apache-2.0 | Ideas for reading citations, usage limits in the database, full text search, chunk size and halving a refused batch; model for the user interface |

## Ported code

Code that follows its source closely. The files name the source as well. **When you port code, add a line here**, and the
licence text below if it is not there yet.

| Our file | Source | Licence |
|---|---|---|
| `backend/modules/programming/src/main/kotlin/de/unistuttgart/iste/meitrex/programming/git/PushChecks.kt` (check of the tree) | Artemis, `LocalVCPrePushHook` | MIT, text 1 |
| `backend/modules/ai/src/main/kotlin/de/unistuttgart/iste/meitrex/ai/`: `tutor/Prompts.kt`, `assist/Hints.kt`, `assist/ProactiveFeedback.kt` (wording of prompts) | MEITREX tutor_service | MIT, [LICENSE](LICENSE) |
| `frontend/` | MEITREX frontend | MIT, [frontend/LICENSE](frontend/LICENSE) |
| `services/docproc/src/meitrex_docproc/`: `office.py`, `process.py` | mpa-corpus-tool, `python/office-convert`, `python/plugin-sdk` | Apache-2.0, [text and notice](services/docproc/licenses/mpa-corpus-tool) |
| `frontend/components/office/`: `session.ts`, `frame/main.ts`, `frame/pinch.ts`, `frame/classicWorkers.ts` (isolated viewer for Office files) | note, `packages/plugins/file/src/office`, `vite.config.ts`, `packages/client/public/sandbox` | MIT, text 2 |
<!-- add further rows here -->

### Text 1: Artemis

> MIT License
>
> Copyright (c) 2026 TUM Applied Education Technologies
>
> Permission is hereby granted, free of charge, to any person obtaining a copy
> of this software and associated documentation files (the "Software"), to deal
> in the Software without restriction, including without limitation the rights
> to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
> copies of the Software, and to permit persons to whom the Software is
> furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all
> copies or substantial portions of the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
> IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
> FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
> AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
> LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
> OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
> SOFTWARE.

### Text 2: note

> MIT License
>
> Copyright (c) 2026 Niklas Krieger and Steffen Becker
>
> Permission is hereby granted, free of charge, to any person obtaining a copy
> of this software and associated documentation files (the "Software"), to deal
> in the Software without restriction, including without limitation the rights
> to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
> copies of the Software, and to permit persons to whom the Software is
> furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all
> copies or substantial portions of the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
> IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
> FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
> AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
> LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
> OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
> SOFTWARE.

## Data

| Data | Licence | Where |
|---|---|---|
| [List of Dirty, Naughty, Obscene, and Otherwise Bad Words](https://github.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words) | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) | `backend/modules/media/src/main/resources/profanity`, `de.txt` and `en.txt` |
| Player types: the Gamification User Types Hexad by Andrzej Marczewski | [CC BY-NC-ND 4.0](https://creativecommons.org/licenses/by-nc-nd/4.0/), according to [HCI Games](https://hcigames.com/user-types-hexad/) | Names and idea of the six types, in `backend/modules/gamification` and `frontend/components/gamification/player-hexad-type-survey` |
| Survey on player types: Hexad-12, by Jeanine Krath, Maximilian Altmeyer, Gustavo F. Tondello and Lennart E. Nacke, "Hexad-12: Developing and Validating a Short Version of the Gamification User Types Hexad Scale", CHI 2023, [doi:10.1145/3544548.3580968](https://doi.org/10.1145/3544548.3580968) | Published by the authors; **not covered by the licence of MEITREX** | The 12 statements, word for word, in `frontend/components/gamification/player-hexad-type-survey/statements.ts` |

The licence of MEITREX does not cover the model and the statements of the last two rows. Whoever uses them outside of
MEITREX, or MEITREX commercially, has to check the terms of their authors.

## Linked, not included

[EduIDE](https://github.com/EduIDE), Technical University of Munich, gives students an IDE in the browser. MEITREX only
opens a link to an installation of it; no code of it is in this repository. The IDE is under the MIT licence, its control
plane and Helm chart under EPL-2.0. It is built on [Eclipse Theia](https://github.com/eclipse-theia/theia) (EPL-2.0 or GPL-2.0 with
Classpath Exception). Its Artemis extension [Scorpio](https://github.com/EduIDE/scorpio) (MIT, Copyright (c) 2024 TUM AET)
showed us how an IDE is opened with a repository.

## Services that run beside MEITREX

Used unchanged, over the network or as a separate process.

| Software | Licence | For |
|---|---|---|
| [RustFS](https://github.com/rustfs/rustfs) | Apache-2.0 | Files |
| [Keycloak](https://github.com/keycloak/keycloak) | Apache-2.0 | Sign-in and users |
| [PostgreSQL](https://www.postgresql.org) and [pgvector](https://github.com/pgvector/pgvector) | PostgreSQL Licence | Database and semantic search |
| [LibreOffice](https://www.libreoffice.org) | MPL-2.0 | Office documents to PDF, in the docproc image |
| [FFmpeg](https://ffmpeg.org) | LGPL-2.1 or later; builds with certain parts are under the GPL | Audio and frames of videos, in the docproc image as packaged by Debian |
| [LiteLLM](https://github.com/BerriAI/litellm) | MIT, except its directory `enterprise` | Optional gateway to language models, Compose only |
| [BusyBox](https://busybox.net) | GPL-2.0 | Copies files into build pods and the sign-in design into Keycloak |
| [tini](https://github.com/krallin/tini) | MIT | First process in the docproc image |

## Main libraries

**HyLiMo**, the language and editor for UML diagrams in assignments, by the
[HyLiMo contributors](https://github.com/hylimo): MIT, Copyright (c) 2024. Its package `@hylimo/diagram-ui` is under EPL-2.0
and uses Eclipse Sprotty (EPL-2.0 or GPL-2.0 with Classpath Exception). Both are used unchanged.

| Part | Libraries | Licence |
|---|---|---|
| Backend | Kotlin, Spring Boot, Spring GraphQL, Spring Modulith, Hibernate, Flyway, Micrometer, DGS code generation, AWS SDK for Java, openai-java, docker-java, fabric8 Kubernetes client | Apache-2.0 |
| | graphql-java and its extended scalars, jsoup | MIT |
| | JGit (git server) | EDL 1.0 (BSD-3-Clause) |
| | PostgreSQL JDBC driver | BSD-2-Clause |
| | Logback | EPL-2.0 or LGPL-2.1 |
| Tests | MockK, ArchUnit; Testcontainers | Apache-2.0; MIT |
| Frontend | React, React Router, Vite, Relay, MUI, Tailwind CSS, Monaco editor, monaco-vscode-api, monaco-languageclient, Tiptap, Slate, Vidstack, react-pdf, Recharts, Swiper, Motion, react-oidc-context, graphql-ws, Zustand, Yup | MIT |
| | [@silurus/ooxml](https://github.com/yukiyokotani/office-open-xml-viewer) (Word, PowerPoint and Excel files in the browser), Copyright (c) 2026 Yuki Yokotani; contains MathJax, STIX Two Math, Natural Earth data and Rust packages, see its `THIRD_PARTY_NOTICES.md` | MIT; parts Apache-2.0 and others |
| | oidc-client-ts, Formik | Apache-2.0 |
| | DOMPurify | MPL-2.0 or Apache-2.0 |
| | Fonts Quicksand, Roboto, Roboto Mono, Carlito (Copyright 2013 The Carlito Project Authors), Caladea (Copyright 2012 The Caladea Project Authors) | OFL-1.1 |
| Document processing | FastAPI, python-pptx | MIT |
| | HTTPX | BSD-3-Clause |
| | OpenCV | Apache-2.0 |
| | pypdfium2, with PDFium | Apache-2.0 or BSD-3-Clause; BSD-style |
| | Pillow | MIT-CMU |

Libraries that these bring along are listed in the lock files (`frontend/pnpm-lock.yaml`, `services/docproc/uv.lock`) and by
`./gradlew :app:dependencies`.
