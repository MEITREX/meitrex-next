# GraphQL

The web application talks to the core through one GraphQL API at `/graphql`. All operations are in the
[reference](../reference/graphql/index.md), which is generated from the schema files. `./dev token lecturer` prints a token for trying
something out:

```bash
curl http://localhost:8080/graphql -H "Authorization: Bearer $(./dev token lecturer)" \
  -H 'Content-Type: application/json' -d '{"query": "{ currentUserInfo { id userName } }"}'
```

## The schema comes first

The files `backend/schema/src/main/resources/graphql/<module>/*.graphqls` are the source. The build generates the DTOs from
them, the web application checks every query against them, and the comments become the reference. So write comments for
readers who don't know the code, and start with who may use an operation if it isn't every member of the course.

- **Add, don't change.** Removing a field or making an argument mandatory breaks web applications that are still open in a
  browser. Mark what is old with `@deprecated(reason: "…")`.
- `updateX` changes an object as a whole, `mutateX(id) { … }` changes its parts, `deleteX` returns the id.
- Queries that take a list of ids keep its order.
- Limits belong in the schema, as directives: `@NotBlank`, `@Size(max: 255)`, `@PositiveOrZero`. The core checks them before
  your code runs.
- Rich text and other free structures have the type `JSON`.

## Fields of other modules

A module can add fields to a type of another module:

```graphql
extend type Skill {
  skillLevels: SkillLevels @skipcodegen
}
```

`@skipcodegen` leaves the field out of the DTO. The module that declares it resolves it in a controller. Use
`@BatchMapping`: it gets all parents of an answer at once, so a page with 100 contents still needs one SQL statement.
`CoursePageScenario` fails if the number of statements grows with the size of a course.

Data that many fields need, such as the state of a student in a course, comes from a `DataLoader`.
`LearningLoaders` in the module `content` shows how.

## Paging, sorting, filters

Few queries need them. Those that do look like this:

```graphql
query {
  courses(
    filter: {title: {contains: "algorithms", ignoreCase: true}}
    sortBy: ["startDate"], sortDirection: [DESC]
    pagination: {page: 0, size: 20}
  ) {
    elements { id title }
    pagination { totalElements hasNext }
  }
}
```

Use the types [`Pagination`](../reference/graphql/common.md#type-pagination),
[`PaginationInfo`](../reference/graphql/common.md#type-paginationinfo) and the filters from the shared schema, and the
functions in `platform/util/Pagination.kt`:

```kotlin
val page = courses.findAll(filter?.title.toSpecification<CourseEntity>("title"), pagination.toPageable(sort))
```

Allow sorting by named fields only, and end with the id. Without it, two pages can show the same row. `checkedSort` in
the module `course` does both.

A filter that contains filters needs a limit, because each part is a condition for the database. `requireSimple` in the
module `course` allows 50 parts in 5 levels.

## Errors

A failed query or mutation still has the HTTP status 200, except for a missing or expired token (401) and the
[limits](#limits) on requests (413, 429). The error is in `errors`,
and what a client needs is in `extensions`:

```json
{"message": "This content is not open yet.",
 "extensions": {"code": "NOT_AVAILABLE", "exception": "InvalidInputException"}}
```

| Throw | When | Code |
|---|---|---|
| `MeitrexNotFoundException` | The object doesn't exist | `NOT_FOUND` |
| `NoAccessToCourseException`, `MissingGlobalPermissionsException` | The user may not do this. The functions in [Permissions](permissions.md#check-access) throw them | `NO_ACCESS` |
| `InvalidInputException` | The request breaks a rule | Your own, if the web application has to react to it |
| `ResourceAlreadyExistsException` | It exists already | |
| `FeatureDisabledException` | An administrator has switched it off | `FEATURE_DISABLED` |
| `LimitReachedException` | The user has used up what is allowed | `LIMIT_REACHED` |

Write the message for the person who reads it: what is wrong and what to do. For an error of your own implement
`UserFacingException`.

Any other exception is a fault of ours. The user sees "Something went wrong" with a reference, and the log has the details
under the same reference.

The web application has pages of its own for `NO_ACCESS` and `NOT_FOUND`. Everywhere else `errorText(error)` turns any
failure into a text, see [Frontend](frontend.md#requests).

## Limits

A query can be 25 levels deep. An answer can have 200,000 values, otherwise the client gets `RESPONSE_TOO_LARGE`. Mutations in one
document run one after another, and data loaded before a mutation is loaded again after it.

A request can be 1 MB large (`REQUEST_TOO_LARGE`). Six requests of one user are worked on at the same time, further ones
wait (`TOO_MANY_REQUESTS` after 30 seconds). The start of a subscription counts as a request, but not the time that it
is open. An SQL statement of a request is stopped after 30 seconds (`TOOK_TOO_LONG`); jobs and listeners have no such
limit. So move work that takes long into an event or a job. A list has at most 1000 elements per page. A connection for
subscriptions carries at most 50 of them, and a user can have 50 connections. These are the defaults. Subscriptions run over the WebSocket only,
queries and mutations over HTTP only. An operator can change most of these numbers, see
[`meitrex.web`](../reference/environment.md).
