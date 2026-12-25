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
- Nobody can have a nickname that is the nickname or user name of somebody else. Whoever stores names in a text listens to
  `UserRenamedEvent`.
- Names that Keycloak has given are remembered for ten minutes, and for another hour if Keycloak doesn't answer. Roles are not
  used any longer than that: without an answer somebody has none. If somebody can't be looked up at all,
  `UserDirectoryUnavailableException` says so. That isn't the same as "there is no such user".
- Roles need one request per user. Use the variant without roles for lists.
- `UserApi.nickname` runs with every request of every user, so that query must stay cheap. It also refuses users who are being
  deleted, and notes once a day that somebody was here.
- `user` is a reserved word in SQL. The schema is therefore quoted in `@Table`.
- Keycloak doesn't tell anybody about deleted accounts, so a job asks every night. Only a clear "User not found" counts:
  Keycloak also answers 404 if the realm or the path is wrong.
