# Leaderboards

A course can have three leaderboards: for the week, starting on Monday, for the month and for all time. Lecturers choose
[which of them](../reference/settings.md#gamification-leaderboards-periods) exist.

## Points

Every attempt at a content of the course counts, also a failed one:

```text
points = 100 × correctness × 2^(−0.75 × number of earlier attempts)
```

rounded to a whole number. The more often somebody tries a content, the less it gives:

| Attempt | 100 % correct | 80 % correct |
|---|---|---|
| 1 | 100 | 80 |
| 2 | 59 | 48 |
| 3 | 35 | 28 |
| 4 | 21 | 17 |

The 100 is the setting
[Leaderboard points for a perfect first attempt](../reference/settings.md#gamification-leaderboards-points).

- Media count as 100 % correct, so the first time gives 100 points.
- A corrected grade of an exercise sheet is a further attempt and adds points once more.
- Attempts are counted over all time. A repetition months later is still a second attempt.
- With a [decay](../reference/settings.md#gamification-leaderboards-attemptDecay) of 0 every attempt gives the same points. Then practising
  easy contents again and again is the best way up.
- The size of a content plays no role. A quiz with 5 questions gives as much as an exercise sheet for a week.

## Who appears

Members of the course who have collected points in the period. People who have left the course or switched gamification off do not
appear. Others see the nickname, or the user name if there is none.

There is no reset: a new week or month begins with an empty leaderboard, and earlier ones can still be opened.

## Not the scoreboard

The **scoreboard** of a course ranks by power, one of the [reward scores](reward-scores.md#power). It rewards having done much
of the course. Leaderboards reward good results at the first attempt, and the short ones give latecomers a chance.
