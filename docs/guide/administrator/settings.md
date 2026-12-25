# Settings of the installation

**Administration** in the menu has two tabs: **Settings** for the whole installation, and
[**Users**](users-and-roles.md#delete-a-person). You need the role
[`super-user`](users-and-roles.md).

![Administration page with the topics of the settings](/guide/admin-settings.webp)

Use the search, or open a topic. The [reference](../../reference/settings.md) lists all settings. A setting that you have changed says **Changed** with its default, and **Back to default**.
**Only changed** shows all of these. Changes apply at once.

## Three levels

```mermaid
flowchart TD
  D[Default] --> F{Fixed by the<br>deployment?}
  F -- yes --> V[Fixed value]
  F -- no --> G[Value of the installation]
  G --> C{Own value<br>of the course?}
  C -- no --> G2[Global value applies]
  C -- yes --> O[Own value applies]
```

1. **The deployment** can fix a setting. The page shows it, but nobody can change it there. How to do that is described in
   [the operations manual](../../operations/kubernetes.md#switches).
2. **The installation** has the value that you set here.
3. **A course** can have its own value for many settings. See [Course settings](../lecturer/course-settings.md).

For the large features there is one more rule: **what you switch off here is off everywhere.** A course can't switch it on
again. This is so for AI, the forum, anonymous posts, programming exercises, reward scores and gamification.

Some settings exist only here, because they concern everybody: limits and models of the AI, prices and points, the shop, limits for
builds, and what applies until users choose for themselves.

## Settings to look at first

| Setting | Why |
|---|---|
| Gamification until users choose themselves | Decides what people see who have never made a choice. |
| Users may delete their account | Off at first: people then have to ask you. See [Delete a person](users-and-roles.md#delete-a-person). |
| Students can join courses themselves | Off if members should always be added by lecturers. |
| AI features, and the limits | See [AI](ai.md). |
| File types and sizes | Recordings are large. Compare the limit with your storage. |
| Days until chats are deleted, Keep notifications, Keep build logs | Agree on them with your data protection office. |

## If a setting has no effect

- "No effect while … is off": another setting must be on first.
- "Switched on, but users do not see it": the deployment lacks something, for example a model for the tutor. The setting alone
  isn't enough.
- A course has its own value.

When you switch off a feature, the page asks first. Data is kept, and is there again when you switch it on.
