# Player types

Not everybody likes the same game elements. MEITREX uses the **Hexad** model, which describes people by six types, to choose
quests and widgets:

| Type | Is drawn by |
|---|---|
| Philanthropist | Helping others without expecting something in return |
| Socialiser | Company and exchange |
| Free Spirit | Independence and going their own way |
| Achiever | Mastering difficult things |
| Player | Rewards |
| Disruptor | Questioning rules and testing limits |

Nobody is only one type. The platform works with a value from 0 to 100 for each. The six values are independent of each other: all can be
high, and they do not add up to anything.

## The survey

On the dashboard students are asked how much they agree with twelve statements, from 1 (strongly disagree) to 7 (strongly agree). The
statements are those of **Hexad-12**, two for each type, in random order:

> Jeanine Krath, Maximilian Altmeyer, Gustavo F. Tondello, Lennart E. Nacke: *Hexad-12: Developing and Validating a Short Version of the
> Gamification User Types Hexad Scale.* CHI 2023. [doi.org/10.1145/3544548.3580968](https://doi.org/10.1145/3544548.3580968)

```text
value of a type = (mean of the two answers − 1) / 6 × 100
```

So 7 and 7 give 100, 4 and 4 give 50, and 6 and 5 give 75.

All twelve statements need an answer. Whoever skips the survey gets 50 for every type and can answer it later in the settings under
"Gamification". Users also see their values there, and can answer again; the new answers replace the old ones.

The database stores the values, not the answers.

### The strongest type

Where MEITREX needs to know what somebody is like, it takes the type with the highest value, or two types if they share it. If three or more
share it, the survey does not say enough, and nothing is assumed.

### Limits

- Two statements per type make a short questionnaire. In the study it held up well against the long version with 24 statements, but the
  scale for Achiever was a little less reliable than wanted (Cronbach's α = 0.67, 0.7 is the usual minimum).
- The study tested the English statements. How stable the result of a person is over time was not examined.
- Types overlap. Who agrees with the statements for Free Spirit often agrees with those for Achiever and Disruptor, too.
- In the study Achiever and Philanthropist got the highest values on average and Disruptor the lowest. So a high value alone says little
  about a person; the differences between their values say more.

The result chooses quests and widgets. It is not a psychological assessment.

## From types to categories

Game elements are sorted into eight categories. How strongly a type likes a category comes from a study by Tondello, Mora and
Nacke, [Elements of Gameful Design Emerging from User Preferences](https://doi.org/10.1145/3116595.3116627) (CHI PLAY
2017, pp. 129–142):

| Category | Free Spirit | Philanthropist | Achiever | Player | Socialiser | Disruptor |
|---|---|---|---|---|---|---|
| Socialization | 0.003 | 0.104 | 0.283 | 0.263 | 0.480 | 0.125 |
| Assistance | 0.126 | 0.112 | −0.015 | −0.016 | 0.190 | 0.025 |
| Immersion | 0.406 | 0.170 | 0.394 | 0.053 | 0.100 | 0.165 |
| Risk and reward | 0.120 | 0.084 | 0.361 | 0.247 | 0.026 | 0.183 |
| Customization | 0.117 | −0.019 | −0.070 | 0.130 | −0.069 | 0.006 |
| Progression | 0.013 | 0.170 | 0.186 | 0.104 | 0.072 | 0.084 |
| Altruism | 0.149 | 0.377 | 0.179 | 0.143 | 0.227 | 0.093 |
| Incentive | 0.030 | 0.024 | 0.056 | 0.351 | 0.103 | 0.003 |

```text
lead of a type      = (value of the type − mean of the user's six values) / 100
score of a category = (1 + Σ lead of the type × correlation)²
```

The scores are then divided by their sum, so that they add up to 100 %.

The mean is subtracted because most people agree with most statements. Without this everybody would get almost the same shares. Whoever
gives the same answer everywhere has shown no preference and gets the same share for every category, as if they had skipped the survey.

Four examples:

| | Survey skipped | Likes company | Likes rewards | Goes their own way |
|---|---|---|---|---|
| *Free Spirit* | 50 | 58 | 58 | 100 |
| *Philanthropist* | 50 | 92 | 50 | 50 |
| *Achiever* | 50 | 67 | 75 | 75 |
| *Player* | 50 | 50 | 100 | 42 |
| *Socialiser* | 50 | 100 | 33 | 17 |
| *Disruptor* | 50 | 17 | 33 | 83 |
| Socialization | 12.5 % | 15 % | 12 % | 8 % |
| Assistance | 12.5 % | 14 % | 10 % | 12 % |
| Immersion | 12.5 % | 12 % | 12 % | 18 % |
| Risk and reward | 12.5 % | 10 % | 14 % | 15 % |
| Customization | 12.5 % | 11 % | 13 % | 14 % |
| Progression | 12.5 % | 12 % | 12 % | 12 % |
| Altruism | 12.5 % | 15 % | 11 % | 11 % |
| Incentive | 12.5 % | 12 % | 15 % | 10 % |

The differences are moderate, so everybody still sees a bit of everything. When the platform chooses, no category counts for less than 5 %.

What is done with these shares is on the page [How gamification adapts](adaptation.md).

## Where else the type is used

If [Personalised answers](../reference/settings.md#ai-personalisation-enabled) is on, the tutor, hints and feedback get one sentence
about each strongest type, for example to turn help into a small challenge. The model never sees the values.

Administrators can switch [player types](../reference/settings.md#gamification-playerTypes-enabled) off for the whole platform. Then
nobody is asked, and everybody gets the same mix.
