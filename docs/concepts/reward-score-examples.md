# Reward scores: worked examples

These examples use the defaults. They were calculated with the formulas of [Reward scores](reward-scores.md), including the
rounding of each night. "After 7 nights" means that the first nightly calculation after the suggested date counts as the first.

## Health falls slowly, then fast

All contents became late on the same day, and the student does nothing.

| Late contents | After 1 night | After 7 nights | After 14 nights | Reaches 0 |
|---|---|---|---|---|
| 1 | 100 | 88 | 51 | after 20 nights |
| 2 | 99 | 72 | 0 | after 14 nights |
| 4 | 98 | 44 | 0 | after 10 nights |
| 10 | 95 | 0 | 0 | after 7 nights |
| 40 | 80 | 0 | 0 | after 5 nights |

The row with two contents in detail: the losses of the nights are 1, 2, 3, 4, 5, 6 and 7, together 28.

Five nights is the shortest possible time from 100 to 0, because no night takes more than 20.

## Getting health back

A student has a health of 70 and two late contents.

1. After the first: (100 − 70) / 2 = 15, so health is 85.
2. After the second: (100 − 85) / 1 = 15, so health is 100.

Now the same student has a health of 72 and learns one of the two. Health is 72 + 14 = 86. That night the other content, 8 days
late, costs 0.5 × 8 = 4 points.

## Fitness depends on the last result

The contents became due on the same day and are not repeated.

| Due contents | Latest result | After 1 night | After 7 nights | After 30 nights |
|---|---|---|---|---|
| 1 | 100 % | 99 | 93 | 70 |
| 1 | 99 % | 99 | 93 | 52 |
| 1 | 80 % | 98 | 73 | 0 |
| 3 | 80 % | 95 | 19 | 0 |
| 10 | 95 % | 88 | 0 | 0 |

The loss of the first night for one content at 80 %: 1 + 2 × 1 × (1 − 0.64) = 1.72, so fitness is 98.28, rounded to 98.

Many good results cost more than a single bad one, because each due content takes at least 1 point per night.

## Getting fitness back

A student has a fitness of 90 and two contents due, and repeats one of them.

| Before | Now | Calculation | Fitness |
|---|---|---|---|
| 80 % | 80 % | 1 × 10 / 2 = 5 | 95 |
| 50 % | 100 % | 1.5 × 10 / 2 = 7.5, rounded to 8 | 98 |
| 100 % | 50 % | 0.5 × 10 / 2 = 2.5, rounded to 3 | 93 |

The last case needs an assessment that is passed with 50 %. A failed repetition gives nothing.

## Power

| Growth | Health | Fitness | Power |
|---|---|---|---|
| 200 | 100 | 100 | 200 × 1.2 = 240 |
| 200 | 72 | 90 | 200 × 1.162 = 232 |
| 200 | 0 | 0 | 200 |
| 120 | 72 | 90 | 120 × 1.162 = 139 |

Health and fitness only add to growth. A student with a growth of 200 and nothing else is ahead of one with 120 and full
scores, who has 144.

## What this means for a course

- **Suggested dates are what makes health fall.** Dates that are too tight bring everybody down to 0 within two weeks, and then
  the score says nothing any more. Spread them over the weeks.
- An optional content with a suggested date costs health like a required one.
- Contents in a stage that a student can't open yet cost health too, if their date has passed. The student has to finish the
  earlier stage, which is probably late as well.
- With many short intervals of repetition, fitness is hard to hold. Ten contents that become due on the same day cost at least 10
  points per night.
