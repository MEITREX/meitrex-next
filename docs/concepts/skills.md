# Skills and Bloom's taxonomy

A skill level estimates how well a student masters a skill on one level of Bloom's taxonomy. The levels, from easy to
hard: Remember, Understand, Apply, Analyze, Evaluate, Create.

An answer changes skill levels if its item has at least one skill and at least one level of the taxonomy. Items without
skills count for progress only.

## How a level is calculated

MEITREX uses **M-Elo**, a rating system in the style of chess ratings, by
[Abdi et al.](https://files.eric.ed.gov/fulltext/ED599177.pdf). A student who answers an item "plays" against the item.
There are three kinds of ratings, and all start at 0:

| Rating | Belongs to |
|---|---|
| Difficulty | An item, from the answers of all students |
| Ability in a skill | A student and a skill |
| Ability on a level of the taxonomy | A student and a level, over all skills and courses |

For each answer:

1. The platform predicts how likely a correct answer is: `σ(average of the abilities involved − difficulty)`, where
   `σ(x) = 1 / (1 + e^−x)`.
2. It compares the prediction with the answer, which counts as either right or wrong.
3. An unexpected answer moves the ratings a lot, an expected one a little. After a correct answer the abilities rise and
   the item gets easier. After a wrong one it is the other way round.
4. The more answers a rating is based on, the less it moves: each step is multiplied by `1 / (1 + 0.05 × answers so far)`.
5. The change is divided among the abilities involved.

The level shown is `σ(0.5 × ability in the skill + 0.5 × ability on the level)`, as a percentage.

An answer counts as right if it reaches 75 % of the points, see
[the settings of skill levels](../reference/settings.md#skill-levels). For questions this makes no difference, because they are
either right or wrong. For exercises with points it does.

## Examples

A new student answers new items, each with one skill and one level of the taxonomy.

| Answers | Level shown afterwards |
|---|---|
| Right | 54 % |
| Right, right, right | 60 % |
| 5 times right | 65 % |
| 10 times right | 71 % |
| 20 times right | 77 % |
| Right, right, right, wrong | 47 % |
| Wrong | 38 % |
| Wrong, then 3 times right | 52 % |

- **50 % is the neutral value**, not "half of it learned". It means that nothing is known about the student beyond the average.
- Before the first answer a level is 0 and not shown. So even a first wrong answer raises it, to 38 %.
- Answering the same easy item again helps less and less, because its difficulty falls: after ten right answers to the same
  item the level is 60 %, not 71 %.
- Right answers in one skill also raise the starting point of others, through the ability on the level of the
  taxonomy. The levels of the other skills change only with their own next answer.

## Where the levels appear

The page "Skills" of a course shows each level with a name:

| Level | Name |
|---|---|
| below 50 % | Basic |
| from 50 % | Iron |
| from 65 % | Bronze |
| from 75 % | Gold |
| from 85 % | Emerald |

The page "Learning progress" shows one value for each skill: the average of its levels that are above 0. It can show the
average of everybody beside it, if at least ten people have answered something in this skill. That average is rounded to 10 % and
the number of people down to a multiple of five, so that nobody can work out the value of a single person.

[Daily quests](achievements-quests.md) pick exercises for weak skills. Suggestions and the order of stages do not use skill
levels.

## In the code

`MElo.kt` in the module `skilllevel`. The factors 0.05 and 0.5 and the starting value are fixed in the code. Every change is
kept in a log with the prediction before the answer.
