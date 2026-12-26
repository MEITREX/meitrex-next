# user

Knows who somebody is. Accounts, passwords and roles of the platform are in Keycloak; this module asks for them and adds what
Keycloak doesn't know: the nickname and the preferences.

| | |
|---|---|
| API | [Users](../../reference/graphql/user.md) |
| Settings | [Users](../../reference/settings.md#users) |
| Called by others through | `UserApi`: names, look-up by user name or address, preferences |

## Where things are

- `KeycloakClient` reads users and roles from the admin API of Keycloak. Its service account may only read,
  and delete accounts if the installation allows it.
- `Nicknames` holds the names users have chosen for themselves.
- `Accounts` knows everybody the platform may have data of, and deletes them. See [Deletion](../deletion.md#users).
- `Preferences` holds what users have chosen about gamification and notifications. An empty value means that the default of
  the administrator applies.

## Good to know

- **Two kinds of names.** Everybody signed in may read `PublicUserInfo`: the nickname, or the user name of people without one,
  never both. `UserInfo` has the real name and the user name. Only super users and those who teach the person get it. Never put
  a real name or user name where fellow students can see it.
- **Being added to a course unlocks no name.** Otherwise everybody with a course could look up anybody. Until the person has
  joined or opened the course, those who teach it get what was typed to add the person, see `CourseApi.notYetOpenedBy`.
- **An entry with "@" is an e-mail address**, never a user name, and only finds the account if Keycloak says that the address is
  verified. Users can choose the one and change the other. The search of super users also finds unverified addresses.
- **Nobody can have the name of somebody else, or one that looks like it.** `lookOf` in `Nicknames.kt` makes "Аnna" with a
  Cyrillic letter, "ANNA" and "anna" the same. The look of a nickname is unique in the database. For user names Keycloak is
  asked, for the name as typed and in Latin letters. Nicknames can only have letters of scripts that are in use today.
- A user name comes before a nickname. If an account gets a name that somebody has as nickname, that nickname gets a number,
  and its owner a notification. This is checked at the first request of the account each day.
- Whoever stores names in a text listens to `UserRenamedEvent`.
- Names that Keycloak has given are remembered for ten minutes, and for another hour if Keycloak doesn't answer. Roles are not
  used any longer than that: without an answer somebody has none. If somebody can't be looked up at all,
  `UserDirectoryUnavailableException` says so. That isn't the same as "there is no such user".
- Roles need one request per user. Use the variant without roles for lists.
- `UserApi.nickname` runs with every request of every user, so that query must stay cheap. It also refuses users who are being
  deleted, and once a day notes that somebody was here and checks the nicknames of others, as described above.
- `user` is a reserved word in SQL. The schema is therefore quoted in `@Table`.
- Keycloak doesn't tell anybody about deleted accounts, so a job asks every night. Only a clear "User not found" counts:
  Keycloak also answers 404 if the realm or the path is wrong.
