# platform

What all modules use: security, errors, settings, events, files and helpers for the database. It knows no module.

| Package | Content |
|---|---|
| `security` | Sign-in, `LoggedInUser`, checks of access. See [Permissions](../permissions.md) |
| `error` | Exceptions with a message for users. See [Errors](../graphql.md#errors) |
| `event` | `DomainEvents`, repetition of failed listeners. See [Events](../events.md) |
| `graphql` | Scalars, validation, limits, order of resolvers |
| `settings` | Settings that administrators change |
| `storage` | `ObjectStorage`: files in RustFS or another S3 storage |
| `persistence` | `MeitrexRepository`, `getOrThrow`, look-ups that keep the order of ids |
| `util` | Paging, filters, plain text of rich text |

## Settings

`SettingsService.get(setting, courseId)` finds the value in this order:

1. pinned by the deployment,
2. set for the course, if the setting allows it,
3. set for the whole installation,
4. the default in the code.

A switch with `globalOffWins` that is off for the installation is off in every course. With `courseValueBySuperUserOnly` a course can
have its own value, but only a `super-user` can give it one; lecturers see it. For limits, `SettingsService.isReached` knows that 0 means
no limit.

A replica may use a value for up to 10 seconds after another one has changed it. Add settings as described in
[A setting](../adding-a-feature.md#a-setting). All of them are in the [reference](../../reference/settings.md).

## Files

Give clients an address with `uploadUrl` or `downloadUrl` instead of passing bytes through the core. `internal = true` returns an address
that works for services inside the deployment, such as docproc. Check whatever was uploaded, because an address can't limit
it. The module [media](media.md#an-upload) shows how.

## Defaults

`platform-defaults.properties` holds what every start needs, also that of a test: paths, transactions, events, Flyway. The
file `application.yaml` in `:app` maps the [environment variables](../../reference/environment.md).

## When to add something here

Only if several modules need it and it has nothing to do with learning. Two modules that look alike are no reason.
Interfaces between modules belong into `:contracts`.
