# How gamification adapts

Each student has a share for each of eight categories, at first derived from the [player type](player-types.md). The shares decide which
widgets a course page shows and which special [daily quest](achievements-quests.md#daily-quests) comes up.

## Categories

| Category | Widget | Quest |
|---|---|---|
| Socialization | Leaderboard this week | Move up a rank |
| Altruism | Open questions of the forum | Answer a question |
| Assistance | Forum activity | Ask the tutor |
| Progression | Level and experience points | Complete a stage |
| Incentive | Achievements | Receive an item |
| Risk and reward | Lottery | Play the lottery |
| Customization | Items | Equip an item |
| Immersion | Message of the tutor | none |

A category whose element is switched off is left out.

## Choosing

Each time a widget or a quest is needed, the platform takes the category that is **furthest behind its share**:

```text
lead = (recommendations so far + 1) × share − recommendations of this category so far
```

The category with the largest value wins. So over time each category appears as often as its share says, without chance. A
share counts as at least 5 %, or a category could disappear for good.

The recommendations are counted per course, separately for widgets and quests.

**Example.** The shares are 50 % for A, 30 % for B and 20 % for C. The first four recommendations are A, B, C, A.

Widgets change every 12 hours, at midnight and at noon. Students can choose how many they see, 0 to 8 (2 at first), and
how often they change, from every hour to once a week.

## Feedback

From time to time a widget asks: "How often do you want to see this widget?"

| Answer | Share of the category | Next question about it |
|---|---|---|
| More often | 5 points more | Earlier |
| Just right | stays | Later |
| Less often | 5 points less | Earlier |

After that all shares are divided by their sum again. A share of 12.5 % becomes about 17 % with "More often".

The first question comes after 8 days. "Just right" makes the time between two questions 1.5 times as long, the other answers make
it that much shorter, always between [8](../reference/settings.md#gamification-playerTypes-feedbackMinDays) and
[30 days](../reference/settings.md#gamification-playerTypes-feedbackMaxDays).

Answering the survey later, or once more, starts again from the player type. Feedback given before is then lost.

## Without adaptation

Whoever chooses "On" instead of "On, adapted to me" gets the same share for every category, like somebody who skipped the survey, and is not asked for
feedback. The same holds for everybody if [player types](../reference/settings.md#gamification-playerTypes-enabled) are off.

## In the code

`Recommendations.kt` in the module `gamification`: `categoryScores` translates types to shares, `mostWanted` chooses.
