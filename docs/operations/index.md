# Operations

These pages are for those who install MEITREX and keep it running.

| You want to | Read |
|---|---|
| Try it, show it, or develop | [Docker Compose](compose.md), one command on your own computer |
| Run it for real courses | [Kubernetes](kubernetes.md), with the Helm chart |
| Give students an IDE in the browser | [EduIDE](eduide.md), in addition to Kubernetes |

There is no supported way to run real courses with Docker Compose. The files for it have public passwords and no TLS.

## Decide first

| Question | If yes |
|---|---|
| Do you have PostgreSQL, S3 storage or Keycloak already? | The chart can [use them](kubernetes.md#your-own-postgresql-s3-or-keycloak) instead of installing its own |
| Should the tutor, the search by meaning and summaries work? | You need an OpenAI-compatible API, see [AI](kubernetes.md#ai) |
| Do courses use programming exercises? | Student code runs in your cluster. Read [Programming exercises](kubernetes.md#programming-exercises) before |

Everything can be changed later.

## In operation

- [Upgrades](kubernetes.md#upgrades), [Backup](kubernetes.md#backup) and [Watching it run](kubernetes.md#watching-it-run)
- [Settings](../guide/administrator/settings.md) that administrators change in the application
- [Environment variables](../reference/environment.md) of all processes
- [What happens to deleted data](../concepts/deletion.md), also for questions about data protection
- [Architecture](../development/architecture.md), if you want to know what the processes do
