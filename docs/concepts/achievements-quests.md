# Achievements and quests

## Achievements

Every course has the same eight achievements:

| Name | Goal |
|---|---|
| A First Start | Open the course once and complete its first chapter |
| Quizzer | 2 quizzes with 100 %, or 4 with at least 50 % |
| Quiz Master | 5 quizzes with 100 % |
| Forum Answer | 3 answers to questions of others in the forum |
| Login Achievement | Open the course on 3 days in a row |
| Curious | 5 questions to the tutor about the lecture |
| Fast Fashion | Receive 5 items |
| Gambler | 5 lottery runs |

Each gives 1000 coins and 30 [experience points](experience.md).

**Follow-ups.** The last six are followed by a harder version as soon as they are completed: "Quiz Master 2" needs 15 quizzes,
"Quiz Master 3" needs 45, always three times as many. The count goes on, so the first 5 are included.
There are [up to 10 follow-ups](../reference/settings.md#gamification-achievements-followUps).

- A quiz counts once for each result that is asked for, and again when it is passed while it is
  [due for repetition](spaced-repetition.md#assessments).
- At most [10](../reference/settings.md#gamification-contributionsPerDay) answers in the forum and as many questions to the tutor
  count per day.
- Items and lottery runs belong to no course, so they count in all courses of the student. "Fast Fashion" and "Gambler" are
  completed in each course, but give their coins and points only once.
- An achievement disappears while something it needs is switched off, for example "Gambler" without the lottery. Completed ones
  stay visible.

**Who sees them.** Members of the same course see completed achievements, but not how far somebody is with the others.

**Login streak.** The number of days in a row on which a student opens the course. A missed day sets it back to 1. It only
counts for achievements.

## Daily quests

On the first visit of the day each student gets [three quests](../reference/settings.md#gamification-quests-perDay) in each
course. There may be fewer if there is not enough to do. They end at midnight.

The platform draws from four kinds, in random order:

| Kind | Quest |
|---|---|
| Daily Exercise | Complete an assessment |
| Daily Learning | Work through a media content that is not learned yet, required ones first |
| Honing your skills | Complete an assessment for a weak skill |
| Specialty | Something other than learning, see below |

The first three only use contents that are open and whose suggested date has passed.

**Daily Exercise** prefers, in this order: failed and required, new and required, failed and optional, new and optional, due and
required, due and optional. The first choice is taken in four of five cases, so that quests are not predictable.

**Honing your skills** draws a skill, weak ones more often, and takes the lowest level of the
[taxonomy](skills.md) below 80 % for which there is an open assessment.

**Specialty** depends on the [player type](player-types.md):

| Category | Quest |
|---|---|
| Altruism | Answer a question of somebody else in the forum |
| Assistance | Ask the tutor a question about the course |
| Customization | Equip an item |
| Incentive | Receive an item |
| Progression | Complete a stage |
| Risk and reward | Play the lottery once |
| Socialization | Move up a rank on a leaderboard |

A quest for a content is done with the first attempt of the day, **also if it fails**. It rewards trying.

### Reward

A quest gives 200 coins times a multiplier. Whoever completes all quests of a day gets 0.5 more on the next day:

| Day in a row | 1 | 2 | 3 | 4 | 5 |
|---|---|---|---|---|---|
| Multiplier | 1 | 1.5 | 2 | 2.5 | 3 |
| Coins per quest | 200 | 300 | 400 | 500 | 600 |

An unfinished set or a missed day sets the multiplier back to 1. The highest multiplier is 100. A day for which no quest was found
neither helps nor hurts.

If something that belongs to no course, such as equipping an item, completes quests in several courses on the same day, only the
best paid one gives coins.

The numbers are [settings of the platform](../reference/settings.md#gamification-quests-coins).

## In the code

`achievements.json` lists the achievements, `Goals.kt` the kinds of goals, `QuestGenerator.kt` draws the quests, all in
the module `gamification`.
