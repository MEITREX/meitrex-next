# reward

The five scores of a student in a course: health, fitness, growth, strength and power.

| | |
|---|---|
| API | [Reward scores](../../reference/graphql/reward.md) |
| Concept | [Reward scores](../../concepts/reward-scores.md), with [examples](../../concepts/reward-score-examples.md) |
| Settings | [How fast scores fall](../../reference/settings.md#reward-scores) |
| Listens to | `UserProgressUpdatedEvent`, changes of contents, deletion of courses and users |

## Where things are

- `ScoreRules.kt` is the calculation, without database and clock. Change a rule here, and its tests with it.
- `RewardService` applies the rules after an attempt, and once a night to everybody.
- `RewardLogRepository` keeps each change with its reason. The page of a score shows this history.

## Good to know

- Health and fitness fall in a nightly run at 3:00. The time is a [property](../../reference/environment.md) of the installation, not a
  setting.
- The function for a rule returns null if the score stays as it is. Then nothing is written to the history.
- Progress comes from `LearningProgressApi`, which the module `content` implements, for many users at once.
- The scores are not experience points. Those are in [gamification](gamification.md).
