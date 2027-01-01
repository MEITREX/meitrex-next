# Installation on Kubernetes

The chart in `deploy/helm/meitrex` installs the whole platform as one release: the core, the web application, document
processing, build agents, and, unless you bring your own, PostgreSQL, RustFS and Keycloak. All values with their
explanations are in [values.yaml](../../deploy/helm/meitrex/values.yaml).

## What you need

- Kubernetes 1.31 or newer, Helm 3.18 or newer, a storage class
- an Ingress controller or a Gateway (Gateway API)
- **two DNS names** with a certificate: one for the application, one for files (`files.<application>` by default). Browsers
  exchange files with the object storage directly. A third one for Keycloak is better, see
  [Before real users come](#before-real-users-come).
- a network plugin that enforces NetworkPolicies. The build agent refuses to run student code without one.

About 3 CPUs and 5 GiB of memory are requested with the default values.

## Install

Two values are required: `hosts.app`, and `networkPolicy.ingressFrom`, which says who may connect to the pods. With
ingress-nginx:

```yaml
# values.yaml
hosts:
  app: learn.example.org
ingress:
  className: nginx
  preset: nginx            # annotations for uploads, git and subscriptions
  annotations:
    cert-manager.io/cluster-issuer: letsencrypt
networkPolicy:
  ingressFrom:
    - namespaceSelector: {matchLabels: {kubernetes.io/metadata.name: ingress-nginx}}
```

```bash
helm upgrade --install meitrex oci://ghcr.io/meitrex/meitrex-next/charts/meitrex --version <version> \
  --namespace meitrex --create-namespace --values values.yaml
helm -n meitrex test meitrex
```

Helm prints how to read the password of the first administrator. It must be changed at the first sign-in.

With the Gateway API, where the certificate belongs to the Gateway:

```yaml
hosts:
  app: learn.example.org
ingress:
  enabled: false
gateway:
  enabled: true
  parentRefs: [{name: public, namespace: gateways, sectionName: https}]
networkPolicy:
  ingressFrom:           # where the proxy pods of the Gateway run, here Envoy Gateway
    - namespaceSelector: {matchLabels: {kubernetes.io/metadata.name: envoy-gateway-system}}
```

If the controller runs in the network of the nodes, name their addresses instead: `- ipBlock: {cidr: 192.0.2.0/24}`. If your
network plugin can't express it, `networkPolicy.allowAllIngress: true` lets every pod of the cluster connect.

For another ingress controller than nginx, set these yourself: request bodies of 110 MiB for `/git`, not buffered; no limit
on uploads to the files host; read timeouts of at least 10 minutes. Subscriptions are WebSockets that the core closes when
the access token expires; the application then connects again. Limit the open connections per client address there too
(remember that a whole lecture hall can share one address): the core limits what a signed-in user can ask of it, but not
who opens a connection. Send the header `Strict-Transport-Security`, as ingress-nginx does by itself and our HTTPRoutes do.

Only these paths of the core are routed: `/graphql`, `/graphql-ws` and `/git`. **`/internal` and `/actuator` must never be
reachable from outside**; keep that in mind if you write your own routes. `/internal` is for the build agents and shares port
8080 with the rest: the NetworkPolicy opens this port to them, to `networkPolicy.ingressFrom` and to the pod of `helm test`, and
each request needs the secret `build-agent-secret`. So name nothing but the ingress controller in `ingressFrom`.

## Before real users come

Helm lists after each installation which of these points are open.

| Point | What to do |
|---|---|
| Keycloak has the address of the application | Set `hosts.auth`, e.g. `auth.learn.example.org`, with DNS and a certificate. A script that gets into the application then can't use Keycloak's pages. Stay below the same domain, or browsers block the silent sign-in. Choose before the first installation: the address is part of every sign-in |
| Outgoing connections | Name the addresses of your storage, database, Keycloak, AI gateway and Kubernetes API in `networkPolicy.external`. Without them their ports are open to any address. Storage matters most, because document processing opens files of users |
| The user `admin` of Keycloak | Is for the start only. In the realm `master`, create an administrator for each person, with the role `admin` and a second factor, then delete `admin` |
| Images for builds | `programming.builds.allowedImages` allows our two. Add the images of your courses; `[]` allows any image of any registry |
| Builds with internet access | If pods, services or nodes have public addresses, list the ranges in `programming.builds.egressExcept` |
| Traffic between the pods | Is not encrypted, passwords and tokens included. If you don't trust the nodes or the network between them, use a network plugin with encryption (WireGuard, IPsec) or a service mesh |
| Backup | [Set it up](#backup) and practise it |

With a mail server or a directory in `keycloak.extraEgress`, give each rule its address (`to`). MEITREX itself never connects to
EduIDE. Images are named by digest, and you can check where a release comes from:

```bash
gh attestation verify oci://ghcr.io/meitrex/meitrex-next/charts/meitrex:<version> --repo MEITREX/meitrex-next
```

## Switches

| Value | Default | Effect |
|---|---|---|
| `docproc.enabled` | on | Previews, search and the text the tutor works with |
| `ai.enabled` | off | Tutor, hints, summaries, semantic search. Needs an OpenAI-compatible API |
| `programming.enabled` | on | Programming exercises with the integrated git server |
| `programming.buildAgent.enabled` | on | Automatic grading. Without an agent, submissions wait |
| `programming.eduide.enabled` | off | Exercises open in [EduIDE](eduide.md) |
| `metrics.serviceMonitor.enabled` | off | Metrics for the Prometheus operator |
| `postgres.enabled`, `rustfs.enabled`, `keycloak.enabled` | on | Off: use your own, see below |

**Everything else is configured in the application**, on the administration page: which kinds of gamification exist, limits
for the tutor, languages of exercises, limits for builds. An installation can fix such a setting, so that the page shows it
but nobody can change it there:

```yaml
settings:
  pinned:
    user.default-gamification: ALL_GAMIFICATION_DISABLED
    ai.limits.turns-per-day: 50
```

A property without a value of its own goes into `core.config`, with its name from `application.yaml`.

### Limits

What concerns costs, storage and fairness between people is on the administration page, see
[Limits](../guide/administrator/settings.md#limits), and can be pinned as above. What protects the process, or depends on the size of the
machine, is configured here. The [reference](../reference/environment.md) lists all of these with their defaults.

| Limit | Where |
|---|---|
| Requests of a user at the same time and waiting, size of a request, connections, time of an SQL statement | `core.config`, `meitrex.web` |
| Size and memory of a push, number and size of the files in a repository | `core.config`, `meitrex.programming.git` |
| Logs that people get to see | `core.config`, `meitrex.programming.builds` |
| Size, pages and hours of files that are processed | `core.config`, `meitrex.docproc` |
| Time of an answer, rounds of the tutor, jobs at the same time | `ai.config` |
| Files processed at the same time, their time and memory | `docproc` |
| Builds at the same time | `programming.buildAgent.slots` and `replicas` |
| Disk of a build, processes, size of logs and results | `programming.buildAgent.extraEnv`, `MEITREX_AGENT_…` |

```yaml
core:
  config:
    meitrex:
      web: {max-parallel-requests: 12}
      docproc: {max-document-mb: 500, max-pages: 2000}
      programming: {git: {max-files: 50000}}
programming:
  buildAgent:
    extraEnv: [{name: MEITREX_AGENT_WORKSPACE_MB, value: "2048"}]
```

- **More memory first.** A larger push, or more pushes at once, need more of `core.resources`; larger documents need more of `docproc.resources`.
- **Proxies have limits, too.** The preset for nginx lets 110 MiB through to `/git`. For more, raise `max-push-mb` and set
  `nginx.ingress.kubernetes.io/proxy-body-size` in `ingress.annotations`. This applies to all addresses; the core still checks
  the size of its requests itself.
- **A build copies the whole repository,** so `max-content-mb` must fit into the disk of a build.

**Time zone:** `timeZone` (default `Europe/Berlin`) decides when a day begins and ends for daily quests, streaks and
leaderboards. It takes a name from the IANA time zone database.

### AI

```yaml
ai:
  enabled: true
  baseUrl: https://llm.example.org/v1
  existingSecret: meitrex-ai      # key: api-key
  models: {chat: qwen3-32b, embedding: bge-m3}
```

A role without a model switches off what needs it. The roles are described in
[the design](../design/ai-and-documents.md#_3-3-model-roles). A gateway such as LiteLLM in front of the provider gives you
budgets and several providers; the chart does not install one. Course material and questions of students go to this
address, so clear with your data protection office who runs it.

For a model server of your own, see [slow models](../guide/administrator/ai.md#slow-models-or-a-server-of-your-own). Its options go into
`ai.config`, for example `{reasoning: {utility: none, verifier: none}, timeouts: {search: 10s}}`.

### Programming exercises

Builds run as Jobs in a namespace of their own (`<fullname>-builds`), with Pod Security `restricted`, without network and
without access to the cluster. The agent checks at its start that build pods really have no network.

**The Kubernetes executor has been tested against a simulated API only.** In a real cluster (kind) we have seen the agent
start and its network check pass, but no complete build. Try an exercise from push to result before a course relies on it.

- `programming.builds.allowEgress` lets lecturers allow the internet per exercise. Private address ranges stay closed, except for
  name resolution. Close public ranges of the cluster with `programming.builds.egressExcept`.
- `programming.builds.allowedImages` limits the images for builds. The default is our images for Java and Python; the image of the
  language template is always allowed. An entry with `/` at the end stands for everything below it, e.g. `registry.example.org/courses/`.
- An exercise keeps the image it was created with, e.g. `ghcr.io/meitrex/build-java:25-1.2.3`, so an upgrade doesn't change its
  libraries and results. To move it to a newer image, change it in the exercise.
- `programming.buildAgent.runtimeClassName: gvisor` adds a second wall, if the cluster has it.
- **Only one core while programming is on**, because the git volume belongs to one pod. The chart refuses more. An upgrade
  interrupts the platform for as long as the core takes to start.
- More builds at once: `buildAgent.slots` and `buildAgent.replicas`. Agents need stable, unique names, because each cleans up
  its own leftovers; the chart takes care of it.
- An agent outside the cluster is not supported by the chart: it would need `/internal`, which is not routed.

## Secrets

The chart creates one Secret (`meitrex` for a release of that name), generates what is missing, and never changes it
afterwards. `helm uninstall` keeps it. To supply values, use `secrets.values`, or create the Secret yourself and name it in
`secrets.existingSecret`.

**With Argo CD or `helm template | kubectl apply` you must create it yourself**: there the chart can't read the existing
Secret and would generate new passwords each time.

| Key | For |
|---|---|
| `postgres-admin-password` | Superuser of the bundled PostgreSQL |
| `postgres-password` | Database user of the core |
| `keycloak-db-password` | Database user of Keycloak |
| `keycloak-admin-password` | User `admin` of the Keycloak console |
| `keycloak-client-secret` | Client `meitrex-core` |
| `super-user-password` | First administrator of MEITREX, until the first sign-in |
| `storage-access-key`, `storage-secret-key` | Object storage |
| `docproc-token` | Between core and document processing |
| `git-token-key` | Signs git tokens: base64 of at least 32 random bytes (`openssl rand -base64 32`). A new key ends all tokens |
| `build-agent-secret` | Between core and build agents |
| `ai-api-key` | AI API, only with `ai.enabled` |

Changing a password in the Secret doesn't change it in PostgreSQL or Keycloak. Change it there first.

## Users and sign-in

Users, sign-up rules, password rules and connections to a university directory are managed in Keycloak. Its console is not
public by default:

```bash
kubectl -n meitrex port-forward svc/meitrex-keycloak 8080
# http://localhost:8080/keycloak/admin, user "admin"
```

The realm is imported once. Later changes of the realm in the chart don't reach an existing installation and must be made
in the console. For LDAP or mail servers, open the connection with `keycloak.extraEgress`.

**E-mail addresses:** lecturers can add members by e-mail address, but MEITREX only finds addresses that Keycloak marks as
verified. Switch on "Email verified" for accounts that you create by hand, and "Trust Email" for an LDAP directory or identity
provider that you trust. Otherwise lecturers have to enter user names. An entry with `@` always counts as an e-mail address: if
your user names look like addresses, they are found only through the verified address of the account.

Users can't change their own address. If yours should, allow it under **Realm settings**, **User profile**, `email`, but only
with "Verify email": a changed address then counts again after it is confirmed.

**People who register themselves:** this is off. `keycloak.registration: true` at the first installation switches it on together with
"Verify email", and lets people enter and change their address. Nobody can finish the registration before you have entered a mail
server under **Realm settings**, **Email**, and opened the connection to it. To switch it on later in the console, do all three:
"User registration" and "Verify email" under **Login**, and for `email` in the **User profile** the right to edit for users, without which the
page doesn't ask for the address. Without "Verify email" no address is verified, and lecturers can't add these people by address.

## Deleting people

Administrators delete people with all their data in MEITREX. [Deleted data](../concepts/deletion.md#a-user) says what goes and what
stays. For you as the operator:

- **The account in Keycloak** is deleted too, with `keycloak.deleteAccounts` (on by default) or `keycloak.external.deleteAccounts`
  (off by default). MEITREX needs the role `manage-users` for this. **Whoever gets the key `keycloak-client-secret` can then set the
  password of everybody, administrators included.** Keycloak has no smaller right: we tried its fine-grained permissions (26.8), and
  the permission to delete accounts includes the one to set passwords. If that is too much, switch it off and delete accounts
  in Keycloak yourself. Keep other administrators out of this realm, and limit who can read Secrets in the namespace.
- **Later changes of this value** only reach the core. Give the role to the service account in the console, or take it away:
  **Clients**, `meitrex-core`, first under **Service account roles**, then under **Client scopes**,
  `meitrex-core-dedicated`, **Scope**. Without the second one the role doesn't reach the token.
- **Accounts from a directory** can usually not be deleted by Keycloak, or are created again with the next sign-in. The person may
  then sign in again after about a day, and starts without any data. Block people in the directory if they must stay out.
- **People deleted in Keycloak or in the directory** are noticed at night, and their data is deleted
  [30 days later](../reference/settings.md#user-missing-accounts-keep-days). If more than a tenth of the accounts and more than 10 disappear at
  once, MEITREX takes it for a broken connection, deletes nothing and logs an error. If it was on purpose, raise the
  [limit](../reference/settings.md#user-missing-accounts-limit-percent) for a night.
- **Backups and logs keep data for a while.** Delete old ones on a schedule and tell people how long you keep them. After restoring a
  backup, repeat the deletions made since then: keep a list of the ids, and look for them in the administration.
- **EduIDE:** note the user name before you delete somebody. MEITREX can't delete their workspaces, and afterwards nobody knows the name
  any more. The command is in [section 9.6](../design/programming-exercises.md#_9-6-deleting-the-data-of-a-user) of the design.
- **Programming exercises switched off:** the repositories of deleted people stay on the volume until you switch them on again or delete
  the volume.

## Your own PostgreSQL, S3 or Keycloak

**PostgreSQL 18** (`postgres.enabled: false`, `postgres.external`): create the database, its user, and as a superuser
`create extension vector` and `create extension pg_trgm` in it. The bundled Keycloak needs a database and user of its own on the same server.

**S3-compatible storage** (`rustfs.enabled: false`, `rustfs.external`): path-style URLs, permission to create buckets, and
CORS rules that allow `GET`, `HEAD` and `PUT` from the application's address and expose `ETag`, `Content-Range` and
`Accept-Ranges`.

**Keycloak** (`keycloak.enabled: false`, `keycloak.external`):
[realm.json](../../deploy/helm/meitrex/files/realm.json) shows what the realm needs:

- a public client for the web application (PKCE, redirect to the application's address and to `/silent-sign-in.html` below it),
- the confidential client `meitrex-core` with a service account that has only the role `view-users` of `realm-management`, or
  also `manage-users`, see [Deleting people](#deleting-people),
- from Keycloak 26.8 on, the client scope `kc-admin-api` as a default scope of `meitrex-core`. Without it, Keycloak answers
  401 and user names can't be looked up,
- the realm roles, in the token as `realm_access`,
- e-mail addresses that users can't change without a new check, see [Users and sign-in](#users-and-sign-in),
- "Revoke Refresh Token" switched on, with 0 reuses, so that a stolen token is of little use.

These three variants are rendered and validated in CI, but have not been run yet.

## Upgrades

```bash
helm upgrade meitrex oci://ghcr.io/meitrex/meitrex-next/charts/meitrex --version <version> -n meitrex --values values.yaml
```

Make a backup first. The core changes its database tables when it starts, and the only way back to an older version is
the backup. A new major version of PostgreSQL can't read the old data directory: dump, install, restore.

## Backup

Four things belong together. **Back up the database and the git volume at the same time**, otherwise results point to commits
that don't exist.

| What | How |
|---|---|
| Databases `meitrex` and `keycloak` | `pg_dump`, see below |
| Git repositories, volume `meitrex-repositories` | snapshot of the volume |
| Files, volume `data-meitrex-rustfs-0` | snapshot, or copy the buckets with an S3 client |
| The Secret `meitrex` | encrypted, separate from the rest |

```bash
for db in meitrex keycloak; do
  kubectl -n meitrex exec meitrex-postgres-0 -- pg_dump -U postgres -Fc "$db" > "$db.dump"
done
```

To restore, put the dump into a new database and keep the damaged one until all is well:

```bash
kubectl -n meitrex scale deployment meitrex-core meitrex-keycloak --replicas=0
kubectl -n meitrex exec meitrex-postgres-0 -- psql -U postgres -c 'alter database meitrex rename to meitrex_old'
kubectl -n meitrex exec meitrex-postgres-0 -- createdb -U postgres -O meitrex meitrex
kubectl -n meitrex exec -i meitrex-postgres-0 -- pg_restore -U postgres --exit-on-error -d meitrex < meitrex.dump
# the same for keycloak; then restore the volumes and start again
kubectl -n meitrex scale deployment meitrex-core meitrex-keycloak --replicas=1
```

Practise it once before you need it. A backup also brings back people who were deleted since then, see
[Deleting people](#deleting-people).

## Watching it run

- Logs go to standard output of each container. An error message for users carries a reference; search the core's log for it.
- Metrics: `/actuator/prometheus` on port 8081 of the core and port 8090 of the build agent.
- **Lost follow-up work.** Parts of the platform inform each other through events, for example "quiz finished" leads to
  points. If such a step fails, the core repeats it with growing waits for about a day. After that it logs an error, and
  the event stays in the database with the status `ABANDONED`:

  ```sql
  select listener_id, event_type, publication_date, completion_attempts
  from platform.event_publication where status = 'ABANDONED' order by publication_date;
  ```

  Rows here mean that something is missing for a user. Look for the cause in the log of that time. An alert on this
  query is worth having. The rows are deleted after 30 days (`meitrex.events.keep-abandoned`), because they contain ids of
  users. Rows with a `UserDataDeletionEvent` stay: somebody's data was not deleted completely.

## When something doesn't work

| Observation | Look at |
|---|---|
| The core restarts, its log says that `postgres` is an unknown host | the cluster's DNS server is not covered by `networkPolicy.dns` |
| 502 or a time-out on every page | `networkPolicy.ingressFrom` doesn't match the ingress controller |
| Sign-in fails or ends in a loop | `hosts.app` must be the address in the browser, with https; plain http works on localhost only |
| Uploads or previews fail, the rest works | DNS and certificate of the files host |
| docproc is not ready and logs `landlock_missing` | the nodes need Linux 5.13 or newer with Landlock switched on; for a trial, `docproc.extraEnv` with `DOCPROC_REQUIRE_LANDLOCK` = `"false"` |
| Users appear without names | core log: 401 from Keycloak means that the scope `kc-admin-api` is missing |
| Build agent is not ready | its log; perhaps the cluster ignores NetworkPolicies |
| Submissions wait | Is the agent running, are its slots taken, can the build namespace pull the image? |
| The tutor is missing | `ai.enabled`, the setting `ai.tutor.enabled`, a model for `chat`; all three are needed |
| Core restarts at once | its log; an unknown key in `settings.pinned` stops the start on purpose |

## Uninstall

`helm uninstall` leaves the Secret and the data volumes, so that installing again continues with the old data. Remove them
by hand if you want them gone.
