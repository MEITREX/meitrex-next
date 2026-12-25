# 0006: All game elements in one service

**Date:** 11 May 2025  
**Status:** Kept, as a module instead of a service

## Context

Game elements based on the [player types](../concepts/player-types.md) were planned. It was not clear yet what they would look like and how
many there would be.

## Options

| Option | For | Against |
|---|---|---|
| A service for each player type | Clear responsibility | High effort, many services |
| A service for each game element | Most modular | Very many services, complex coordination |
| One service for all | Little effort at the start, easy to maintain | May grow too large, does not fit the other services |

## Decision

One service for all elements. It allowed a quick start and trying ideas before their structure was clear. The team also had little experience with
distributed services. Splitting it up later was planned if necessary.

## Consequences

- Splitting was never necessary. The elements depend on each other: quests pay coins, coins buy items, items count for achievements,
  achievements give experience points.
- Today it is the module `gamification` of the [core](0010-modular-core.md). It learns about everything through events. No other module depends on it,
  so it can be switched off as a whole.
- [Reward scores](../concepts/reward-scores.md) and [skill levels](../concepts/skills.md) are separate modules, as they were separate services. They
  describe how a student is doing and are also of use without games.
