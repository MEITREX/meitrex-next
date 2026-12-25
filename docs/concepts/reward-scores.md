# Reward scores

Each student has scores in each course. They come from IT-REX, the project before MEITREX, where they
described the condition of a mascot. Health and fitness are for the short term, growth and power for the whole course. Students find them on the page
"Statistics", and power on the "Scoreboard".

| Score | Range | Question it answers |
|---|---|---|
| Health | 0 to 100 | Am I up to date with new contents? |
| Fitness | 0 to 100 | Do I repeat what is due? |
| Growth | 0 to all reward points of the course | How much of the course have I done? |
| Power | from 0 | All of it in one number |

A student starts with a fitness of 100, a growth of 0, and a health of 100 less the loss of one day if contents are already late.

**Every night at 3:00** health and fitness fall, if there is a reason. **After every successful attempt** they can rise.
Failed attempts change neither. When the course has ended, the nightly calculation stops.
[Calculated examples](reward-score-examples.md) show how fast this goes.

## Health

A content is *late* if it is not learned and its suggested date has passed. Students see "Planned for" with the date, and the
history of the scores says "Planned content not done". This includes optional contents and those in
stages that are still locked.

```text
loss per night = 0.5 × Σ (days since the suggested date + 1), rounded down, at most 20
```

The sum goes over all late contents, so the loss grows from night to night.

Whoever finishes a content successfully gets back a share of what is missing:

```text
gain = (100 − health) / (contents still late + 1)
```

The content just finished is not among those still late. With the last late content, health is back at 100.
Repeating a content that was learned before gains nothing while others are late.

## Fitness

Only contents that are due for [repetition](spaced-repetition.md) count.

```text
loss per night = Σ (1 + 2 × days since the date × (1 − correctness²)), at most 20
```

Correctness is that of the latest attempt, and the first day counts as 1. So a content answered perfectly costs 1 point per night, one
answered badly much more.

After a successful repetition of a due content:

```text
gain = (1 + correctness now − correctness before) × (100 − fitness) / (contents still due + 1)
```

Repeating something that is not due gives 1 point. A second repetition on the same day gives nothing.

## Growth

Growth is the sum of the reward points of all learned contents. The page also shows it as a share of all points in the course.
There is no upper limit for the points of a content. High numbers may feel more rewarding, but only the relation between contents
changes the share.

Growth is added up again after each attempt. It falls if a learned content was deleted or its points were lowered, but only
with the next attempt.

## Power

```text
power = growth × (1 + 0.1 × (health + fitness) / 100)
```

So full health and fitness add 20 % to growth. There is a further score, strength, for competitions between students. Nothing
changes it so far, so it is always 0 and not shown.

The scoreboard ranks the members of a course by power. People who have left the course or switched gamification off for
themselves do not appear. Tutors and administrators only appear if they have worked on contents themselves and so have power.

## Settings

All of them can differ from course to course.

| Setting | Default |
|---|---|
| [Reward scores](../reference/settings.md#reward-enabled) | on |
| [Scoreboard](../reference/settings.md#reward-scoreboard-enabled) | on |
| [Health: loss per late day](../reference/settings.md#reward-health-decrease-per-day) | 0.5 |
| [Health: largest loss per day](../reference/settings.md#reward-health-max-decrease-per-day) | 20 |
| [Fitness: loss per late day](../reference/settings.md#reward-fitness-decrease-per-day) | 2 |
| [Fitness: largest loss per day](../reference/settings.md#reward-fitness-max-decrease-per-day) | 20 |
| [Power: bonus for health and fitness](../reference/settings.md#reward-power-health-fitness-bonus) | 0.1 |

Setting both losses to 0 does not stop fitness from falling: the 1 point per due content is fixed. To stop it, switch
repetition or the scores off.

The time of the nightly calculation belongs to the installation: `meitrex.reward.calculation-cron`, by default
`0 0 3 * * *`.

## In the code

`ScoreRules.kt` in the module `reward` holds all formulas. `RewardService.kt` applies them and keeps a log of every change
with its reason, which students see on the page "Statistics".
