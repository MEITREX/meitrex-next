# Items and lottery

Items decorate the profile: pictures, frames, backgrounds and the figure of the tutor. They have no influence on learning.
Students buy them with coins in the shop or win them in the lottery.

## Coins

| Cause | Coins |
|---|---|
| Start | 500 |
| Achievement | 1000 |
| Daily quest | 200 times the [multiplier](achievements-quests.md#reward) |
| First graded submission of an exercise | 500, and an item in half of the cases |
| Selling an item | Its sell value |
| A duplicate in the lottery | Its sell value |

Coins are the same in all courses. Administrators can change the numbers, see
[Gamification settings](../reference/settings.md#gamification).

## Items

| Rarity | Items | Price | Sell value | Chance |
|---|---|---|---|---|
| Common | 36 | 1000 | 500 | 65 % |
| Uncommon | 24 | 5000 | 2500 | 20 % |
| Rare | 12 | 10,000 | 5000 | 12 % |
| Ultra rare | 7 | 20,000 | 10,000 | 3 % |

Two more items are there from the start. Everybody owns an item at most once.

One item of each kind can be equipped: a picture, a frame, a background and a tutor. The tutor can be changed but not
taken off.

## Lottery

A run costs [3000 coins](../reference/settings.md#gamification-lottery-price). The rarity is drawn first, with the chances above, then
an item of that rarity. Whoever already owns the item gets its sell value instead.

**On average a run does not pay off for somebody who sells everything.** The expected sell value is:

```text
0.65 × 500 + 0.20 × 2500 + 0.12 × 5000 + 0.03 × 10,000 = 1725 coins
```

The coins only exist within MEITREX. They can't be bought, and nothing outside of the profile can be paid with them. The
lottery can still be [switched off](../reference/settings.md#gamification-lottery-enabled), and is always off without items.

## Who sees them

People who share a course see each other's level, items and equipped decorations, and so do the lecturers and tutors of the course. Nobody
else does. When somebody got an item is only shown to the owner.
