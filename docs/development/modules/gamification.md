# gamification

Everything playful: experience points, levels, achievements, quests, login streaks, items, leaderboards and the types of
players.

| | |
|---|---|
| API | [Gamification](../../reference/graphql/gamification.md) |
| Concept | [Gamification](../../concepts/gamification.md) and the pages below it |
| Settings | [Switches and amounts](../../reference/settings.md#gamification) |
| Called by others through | `GamificationApi` |
| Listens to | Almost everything that students do |

## Where things are

| File | Content |
|---|---|
| `GamificationListener` | The entrance: turns events into activities |
| `Players` | Points and coins of a user over all courses, and the memory of what was counted |
| `Goals`, `Achievements`, `Quests`, `QuestGenerator` | What users can reach |
| `Items`, `LoginStreaks`, `Leaderboards`, `LevelCurve` | The other game elements |
| `PlayerTypes`, `Recommendations` | The survey, and what follows from it |
| `Features` | What is switched on, for everybody, for a course and for this user |

## Good to know

- **Ask `Features` before you give or show something.** Each element can be off for the installation, for a course or for one
  user, and some need another one.
- **Everything counts once.** The listener stores a key for each event in the transaction that gives the reward. Choose the key so that it
  says what may count only once: the attempt, the task or the day.
- Changes to a player hold a lock on the row of the player. Get it first, then do everything else.
- Achievements and items are a fixed catalogue in the resources of the module. The images are in the frontend, which finds them by
  name or id. Add both together.
- A leaderboard is stored as nothing but scores with a start date. Days and weeks follow the clock of the server.
- What users have asked the tutor isn't stored here, only that they asked.
