# Spaced repetition

People forget less if they repeat something shortly before they would forget it, and with growing gaps. MEITREX does this in
two places: for whole assessments and for single flashcards.

## Assessments

An assessment is repeated if the lecturer ticks "Students should repeat this content" and enters an interval in days. Media
are not repeated.

Every attempt changes the interval of the student for this content:

```text
success:  interval × (1 + correctness − 0.1 × hints)     with at most 10 hints
failure:  interval × 0.5 × correctness
```

After a success the result is rounded to the nearest day, after a failure it is rounded down. It is at least 1 day and at most the
[longest learning interval](../reference/settings.md#content-repetition-maxIntervalDays), 365 days by default.

**The next date is the last success plus the interval.** From then on the content is due for repetition, shown as "Repeat".
A failed attempt does not count as a new date. It shortens the interval, so the content is due earlier, often at once.

### Example

A quiz starts with 7 days.

| Attempt | Calculation | New interval |
|---|---|---|
| Passed, 90 % correct | 7 × 1.9 = 13.3 | 13 days |
| Passed, 100 % | 13 × 2 | 26 days |
| Failed, 40 % | 26 × 0.2 = 5.2 | 5 days after the last success |
| Passed, 80 %, 1 hint | 5 × 1.7 = 8.5 | 9 days |

The first attempt already changes the interval: after a perfect first attempt this quiz comes back after 14 days, not 7.

### Choosing the interval

The first interval matters for about the first month. This is how it grows with every success:

| Start | Always 80 % correct | Always 100 % correct |
|---|---|---|
| 1 day | 2, 4, 7, 13, 23 | 2, 4, 8, 16, 32 |
| 2 days | 4, 7, 13, 23, 41 | 4, 8, 16, 32, 64 |
| 7 days | 13, 23, 41, 74, 133 | 14, 28, 56, 112, 224 |

### Switching it off

With [Repeat learned contents](../reference/settings.md#content-repetition-enabled) off, nothing in the course becomes due. Intervals
are still calculated in the background, so switching it on again continues where it would have been.

## Flashcards

Each card has an interval of its own for each student. It starts at 1 day.

- **Known:** the interval doubles.
- **Not known:** the interval is halved, but is at least 1 day.

The next date is the time of the answer plus the interval. The page "Due flashcards" of a course lists the cards whose date has passed.
Cards a student has never seen are not due; they are learned in their set.

The [longest pause](../reference/settings.md#flashcard-maximum-interval-days) between two reviews is 36,500 days by default, so
in practice there is no limit.

A flashcard **set** can also be repeated as a whole, with an interval like any other assessment. The set and its cards
are counted separately. Going through the due cards of several sets also counts towards the current round of each set.

## What repetition changes

- Due contents appear in the [suggestions](suggestions.md).
- They lower [fitness](reward-scores.md#fitness) until they are repeated.
- Answers in a repetition change [skill levels](skills.md) like any other answer.
- A due content does not lock anything.

## In the code

`nextLearningInterval` in `LearningRules.kt` (module `content`) for assessments, `LearningService.kt` (module `flashcard`)
for cards.
