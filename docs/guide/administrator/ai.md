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
better this time, and works five times a day for each file.

**Tokens in the last 24 hours** shows the use of the installation and of the courses that use the most, next to their limits.

**Rebuild search index** sends all texts to the embedding model again. This costs time and money. You rarely need it: after a
change of the embedding model the index is built again by itself.

## Limits and costs

All limits count the last 24 hours. A token is about three quarters of a word, and each question also sends passages of the
material.

| Limit for | Default | When it is reached |
|---|---|---|
| Each person | 100 questions, 50 hints, 500,000 tokens | The person gets a message. |
| Each course | 50 million tokens | Nobody can use the AI in this course. |
| The whole installation | 200 million tokens | Nobody can use the AI, and new files wait. |

The last two protect your budget; set them to fit it. 0 means no limit. Each person gets one answer at a time.

The page shows tokens, not money. Set a budget with your provider, or in the gateway in front of it. Then a mistake can't
become expensive.

To save, first use a small model for *utility* and *verifier*. Then lower the limits.

## What to tell users about their data

Questions and course material leave MEITREX and go to the model that you have connected. Before you switch AI on:

- Clear with your data protection office who runs the model, where, and whether they keep the data.
- Describe it in the privacy policy of your installation.
- Tell lecturers that their files are processed.

[What is sent](../student/tutor.md#what-happens-with-your-data) is described for students. In addition:

- Uploaded files are sent when they are processed: text, pictures of pages, and sound.
- UML diagrams are sent when they are graded automatically, with the task and the solution.
- Hints send the question and passages from the course, never the solution.
- MEITREX counts the use per person for the limits.

A course can switch each feature off for itself. If you switch **AI features** off, nothing is sent any more.
