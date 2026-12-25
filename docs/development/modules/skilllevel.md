# skilllevel

Works out how well somebody masters a skill, from every single answer.

| | |
|---|---|
| API | [Skill levels](../../reference/graphql/skilllevel.md) |
| Concept | [Skills and Bloom's taxonomy](../../concepts/skills.md) |
| Called by others through | `SkillLevelApi` |
| Listens to | `UserProgressUpdatedEvent`, deletion of contents, items, skills and users |

## Where things are

- `MElo.kt` is the calculation, a rating system like the one for chess. The answer of a student moves the difficulty of the
  item one way and the abilities the other way. It is a pure function with tests of its own.
- `SkillLevelService` loads the ratings, applies the answers of an event and stores levels and their history.

## Good to know

- Only items with a skill and a level of Bloom's taxonomy change the level of a skill.
- The ability on a level of the taxonomy covers all skills and courses of a user. The rating of a skill belongs to one course.
- An event that comes twice is recognised and ignored.
- **Late answers must not bring back deleted items.** Rating and deletion exclude each other with a lock, and before it rates
  an answer the service asks `content` whether the item still exists.
- Figures about all users never name anybody.
