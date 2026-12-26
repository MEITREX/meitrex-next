# AI

The AI features are the tutor, hints and feedback, the grading of UML diagrams, summaries and tags, transcripts, and search by meaning. They
need a language model that you provide.

## Switch it on

1. Connect a model in the [deployment](../../operations/kubernetes.md#ai).
2. Open **Administration**, then **AI status**, and check that the models are ready.
3. Choose under **AI and tutor** which features you want.
4. Ask the tutor a question in a course with material.

Each feature needs its own kind of model:

| Model | Without it |
|---|---|
| Chat | There is no AI at all for users. |
| Utility | The chat model does the small tasks. A cheaper model saves money here. |
| Verifier | Citations are not checked. |
| Embedding | Search and tutor only find words, not meaning. |
| Vision | Pages that consist of pictures can't be read. |
| Transcription | Recordings have no transcript. |
| Rerank | Search results are sorted less well. |

## Status page

![AI status: each model with its state and the tokens of today](/guide/admin-ai-status.webp)

**AI status** shows for each model whether it works, how much it was used today, and its last error. Below you see how many
files are waiting, and which have problems. **Try again** repeats the work for a file. It appears only if the result may be
better this time, and works five times a day for each file, if you don't set another number.

**Tokens in the last 24 hours** shows the use of the installation and of the courses that use the most, next to their limits. Open a course there to give it a limit of its own.

**Rebuild search index** sends all texts to the embedding model again. This costs time and money. You rarely need it: after a
change of the embedding model the index is built again by itself.

## Limits and costs

All limits count the last 24 hours. A token is about three quarters of a word, and each question also sends passages of the
material.

| Limit for | Default | When it is reached |
|---|---|---|
| Each person | 100 questions, 50 hints, 500,000 tokens | The person gets a message. |
| Each course | 100 million tokens | Nobody can use the AI in this course. |
| The whole installation | 400 million tokens | Nobody can use the AI, and new files wait. |

Change them under **Administration**, **AI and tutor**, **Limits**. 0 means no limit; it does not switch anything off. New values
apply at once. Files that wait for a limit go on by themselves within 15 minutes. The last two protect your budget. Each
person gets one answer at a time.

**One large course** may need more than the others: open its **Settings**, **AI and tutor**, and give it an own value for
**Tokens per course**. Only administrators of the installation can do that. The lecturers of the course see the limit, but can't change it.

To choose them, count with **20,000 tokens for a question**: the tutor asks the model about three times for each question, and sends
the passages it has found and the conversation so far each time. Short chats take about 12,000 tokens, long ones up to 35,000.

| | Calculation with the defaults |
|---|---|
| Each person | 500,000 ÷ 20,000 = 25 questions a day |
| Each course | 500 students × 10 questions × 20,000 = 100 million |
| The whole installation | 4 such courses on the same day = 400 million |

The cost of a day is at most this number times the price of your model. If a million tokens cost 0.50 €, a course can cost up to
50 € a day, and the installation up to 200 €. **Tokens in the last 24 hours** on the status page shows what is really used: look
at it after the first weeks, and set the limits to about three times a normal day.

The page shows tokens, not money. Set a budget with your provider, or in the gateway in front of it. Then a mistake can't
become expensive.

To save, first use a small model for *utility* and *verifier*. Then lower the limits.

## A lecture that asks at the same time

50 answers can be written at the same time. When all places are taken, a question waits up to 10 seconds, then the person is asked
to try again. The place goes to the course with the fewest running answers, so one lecture can't shut out the others.

To know how many you need, multiply the questions per second by the seconds an answer takes:

| 500 students, each asks once within | Questions per second | At 15 seconds for each answer |
|---|---|---|
| 1 minute | 8.3 | 125 places |
| 3 minutes | 2.8 | 42 places, the default is 50 |
| 10 minutes | 0.8 | 13 places |

Measure the seconds with your own model: ask the tutor a few questions about a real script. Set the number with
**Answers at the same time**, next to the other limits. You can raise it during a lecture: whoever is waiting gets one of the new
places. If you lower it, running answers are finished.

It counts for each instance of the application. The model has to keep up: 500 questions in 3 minutes are about 500 requests and
3.5 million tokens a minute. Ask your provider for a limit above that, or set fewer places. Otherwise answers fail instead of waiting.

## Slow models, or a server of your own

Look at the last errors under **AI status**, and ask the tutor a question that should cite the material.

| What you see | What helps |
|---|---|
| The first answer after a break takes a minute | The server unloads models that nobody uses. Keep the chat and embedding models loaded there. |
| Answers are slow as soon as several people ask | The server works on one request after the other. Set **Answers at the same time** to what it can do, for example 5: a clear message is better than a long wait. |
| `TIMEOUT` at *embedding* | Search has gone on without it and found only words. Raise `MEITREX_AI_TIMEOUTS_SEARCH`, normally 3 seconds. |
| Sources stay "Not checked" | There is no *verifier*, or it needs longer than `MEITREX_AI_TIMEOUTS_VERIFY`, normally 60 seconds. |
| Hints and feedback take long although they are short | The model thinks first. Set `MEITREX_AI_REASONING_UTILITY` and `MEITREX_AI_REASONING_VERIFIER` to `none`, or `low`, if your model knows `reasoning_effort`. |

These variables belong to the [deployment](../../operations/kubernetes.md#ai) and need a restart of the application.

## What to tell users about their data

Questions and course material leave MEITREX and go to the model that you have connected. Before you switch AI on:

- Clear with your data protection office who runs the model, where, and whether they keep the data.
- Describe it in the privacy policy of your installation.
- Tell lecturers that their files are processed.

[What is sent](../student/tutor.md#what-happens-with-your-data) is described for students. In addition:

- Uploaded files are sent when they are processed: text, pictures of pages, and sound.
- UML diagrams are sent when they are graded automatically, with the task and the solution.
- Hints send the question and passages from the course, never the solution.
- MEITREX counts the use per person for the limits. After a day it no longer keeps who it was.

A course can switch each feature off for itself. If you switch **AI features** off, nothing is sent any more.
