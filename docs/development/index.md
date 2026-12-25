# Development

These pages are for everybody who changes MEITREX. They explain how the parts work together and where to find things. Rules
that code has to follow stand in [Backend](backend.md) and in the [UI guide](ui-guide.md).

## First day

1. [Set up](setup.md) the platform on your computer, with example courses and users.
2. Read [Architecture](architecture.md) and [How things travel](flows.md). After that you know which part to open for a
   given problem.
3. Look up the words of the domain in the [domain model](../concepts/domain-model.md): section, stage, item, skill.
4. Follow [Add a feature](adding-a-feature.md) with a small change of your own.
5. Read [Contribute](contributing.md) before you open a pull request.

## I want to …

| Task | Page |
|---|---|
| Find the code of a feature | [Modules](modules/index.md), [Frontend](frontend.md) |
| Add a query or a mutation | [Add a feature](adding-a-feature.md), [GraphQL](graphql.md) |
| Decide who may do something | [Permissions](permissions.md) |
| Let one module react to another | [Events](events.md) |
| Add an option for administrators | [Add a feature](adding-a-feature.md#a-setting) |
| Store something that belongs to a content or a course | [Deletion](deletion.md) |
| Add a feature area of its own | [Add a module](adding-a-module.md) |
| Test a change | [Testing](testing.md) |
| Change how pages of a PDF or videos are processed | [Document processing](docproc.md) |
| Know why something is as it is | [Decisions](../decisions/index.md), [design documents](../design/ai-and-documents.md) |

## Look up

The [reference](../reference/index.md) lists every operation of the API, every event, every setting and every environment
variable. It is generated from the code.
