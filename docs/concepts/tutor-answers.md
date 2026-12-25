# Answers of the tutor

The tutor is a language model that can look things up in the course. It is meant to answer from the material of the course and to
show where an answer comes from. This page gives an overview; the
[design document](../design/ai-and-documents.md) has the details.

```mermaid
sequenceDiagram
  participant S as Student
  participant T as Tutor
  participant M as Course material
  S->>T: Question
  T->>M: Search with the rights of the student
  M-->>T: Numbered passages
  T-->>S: Answer with [1], [2]
  T->>T: Check each statement against its passage
  T-->>S: Result of the check beside the sources
```

## Where the answer comes from

When a file is uploaded, the platform reads the text of its pages or slides and writes down what is said in a video. This text is
cut into passages. Each passage keeps its place: page, slide or time.

For a question the tutor searches in two ways at once, by words and by meaning, and joins both lists. It can search several times, read on around
a passage, and look up the chapters, the student's own progress and the student's own latest program code.

**The tutor sees only what the asking student may see.** Contents that are not open yet are left out of every search. It can't
change anything, open addresses on the internet or read the data of others. Pictures and links to other websites are removed from
its answers, because a manipulated document could use them to send away what is in the chat.

The solutions of quizzes, the backs of flashcards, sample solutions and hidden tests are not in the text it searches.

## How citations are checked

1. **Do the sources exist?** The model may only cite passages it was given in this chat. The server removes every other number.
2. **What does the source say?** The quote shown with a source is picked by the server from the passage. The model can't invent a quote.
3. **Does it support the statement?** A second call to a model compares each statement with its passage.

| Shown | Meaning |
|---|---|
| Checked: supports the answer | The passage says so |
| Supports only in part | Something in the statement is not in the passage, for example a number |
| May not support | The passage does not say so |
| Not checked | The check failed or is [switched off](../reference/settings.md#ai-tutor-verify) |

If the tutor found material but cites none of it, the chat says "This answer is not based on the course material."

The check changes nothing in the answer, and it is made by a model that can be wrong as well. **The link to the page or the moment in the video is the real check.**

## Hints and feedback

- A **hint** in a quiz is written without knowing the solution. The server compares it with the solution afterwards and drops hints that give away
  too much, also those that name a wrong option.
- **Feedback after a quiz or an exercise** is based on the result, the hints used and the names of the weak skills, not on the answers.

## What the tutor remembers

The last questions and answers of a chat, and a summary of older ones. Other chats have no influence. Chats can only be opened by
their owner. They are deleted [180 days](../reference/settings.md#ai-tutor-retention-days) after the last question, or at any time by their owner.

Questions and the passages found are sent to the model that the operator has chosen. See
[AI in the installation guide](../operations/kubernetes.md#ai).

## Limits

- What lecturers write as instructions for the tutor holds in the chats of their course, not in those about all courses. Students can find
  out what it says.
- Pictures and diagrams are only found through the text in them or a description, if a model for images is set up.
- A student can paste the text of a quiz question into the chat. The tutor is asked to guide and not to solve, but this is no guarantee.
