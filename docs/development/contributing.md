# Contribute

## Before you start

Look for an open issue or open one, so that nobody does the same work. For something that changes how parts work together, describe the
idea first. [Decisions](../decisions/index.md) say why things are as they are.

## A change

1. Create a branch from `main`.
2. Change code, tests and documentation together. Follow the rules in [Backend](backend.md#rules) and in the [UI guide](ui-guide.md#rules).
3. Run the checks of the parts you have touched:

   | Part | Command |
   |---|---|
   | Backend | `./gradlew :modules:<name>:test` in `backend`, and `./gradlew :app:test` if operations, settings or events changed |
   | Frontend | `pnpm lint && pnpm check-format` in `frontend` |
   | docproc | See its [README](../../services/docproc/README.md) |
   | Helm chart | `deploy/scripts/check-chart.sh` |
   | Documentation | `pnpm build` in `docs` |

4. Open a pull request. Say what users notice and how you have tested it. Add pictures if pages look different.

GitHub Actions runs the checks for the parts a change touches. The job `ci` sums them up, security checks included, and must be green.

Keep a pull request to one topic. Rearranging code and changing what it does are two topics.

## Code from others

MEITREX is under the [MIT licence](../../LICENSE). Before you copy code, check that its licence allows it, and add the source to
[ACKNOWLEDGEMENTS.md](../../ACKNOWLEDGEMENTS.md). Don't add test files whose origin you don't know; the tests make their own files.

New dependencies cost work for years. Look first whether what is there can do it. Renovate updates them every Monday.
Images are pinned by digest, which Renovate updates too. For helm and kubeconform it opens a pull request that fails until you
enter the new checksum next to the version.

## Releases

A tag such as `v1.2.3` on a commit of `main` builds and publishes the images and the Helm chart with this version. Before, go through
[Before a release](testing.md#before-a-release).

The workflow refuses commits that are not on `main`, versions that exist already, and images with a critical hole for which there is a
fix. The chart names the images by digest, and the exercise templates name the build images of this version. If a run stops half-way, use
"Re-run failed jobs"; to start afresh, take the next version.

### Settings on GitHub

The files can't do this alone. An owner of the repository sets it once:

- **Environment `release`** (Settings, Environments): required reviewers, no self-review, deployment only from tags `v*`. Without
  reviewers a release starts without a question.
- **Rule for tags `v*`** (Settings, Rules): only maintainers may create them, nobody may change or delete them. This is the real
  protection: whoever may push a tag can also push a changed workflow with it.
- **Rule for `main`**: pull requests with a review, the check `ci` required, no force push.
- **Settings, Actions**: read-only token by default.
- **Settings, Security**: dependency graph, code scanning (results come from the workflows, so leave the default setup off) and private
  vulnerability reporting, to which [SECURITY.md](../../SECURITY.md) points.
- **Packages**: only this repository and maintainers may write.
- Optional: a `CODEOWNERS` file that gives `.github/` and `deploy/` to maintainers.

### When a released image has a hole

The workflow `Released images` looks at the images of the latest release every Tuesday. If there is a fixed package for a serious hole, the
run fails, and it builds the images again from `main` to show whether a new release helps:

- **The job `rebuild` is green:** release the next patch version. Nothing is replaced in place, so operators must upgrade.
- **It is red:** the base image has no fix yet. Merge Renovate's update when it comes, or wait. If the hole doesn't concern us, enter it with a
  reason in `.grype.yaml`.

## This documentation

The site is made with [VitePress](https://vitepress.dev) from the Markdown files in `docs`.

```bash
cd docs
pnpm install
pnpm dev      # http://localhost:5173
pnpm build    # fails for dead links and for pages missing in the sidebar
```

- Write short sentences in the present tense, and say what to do before you say why. Use the words of the user interface.
- Write each fact in one place and link to it.
- Every page needs an entry in the file of its section in `docs/.vitepress/sidebar/`.
- Links to pages are relative and end with `.md`. Links to other files of the repository work too, and lead to GitHub.
- Diagrams are Mermaid code blocks. They are drawn during the build and follow light and dark mode.

### Pages the tutor uses

The tutor explains MEITREX with the pages in `docs/guide/student`. They are part of the core, so a change reaches the tutor with the next build. If a page describes a feature that can be switched off, add its setting to `Help.SWITCHES` in the module `ai`.

### Generated pages

The [reference](../reference/index.md) is written by `docs/.vitepress/reference/` before each build. Don't edit these pages, they are not in git.

| Pages | Source |
|---|---|
| GraphQL | Schema files with their comments |
| Events | `Events.kt`, and the modules for who publishes and listens |
| Settings | `docs/reference/settings.json` |
| Environment variables | `application.yaml`, classes with `@ConfigurationProperties`, tables in the READMEs of frontend and docproc |

`settings.json` is in git because only the running application knows all settings. A test fails if it is out of date. This writes it again:

```bash
cd backend && UPDATE_DOCS=1 ./gradlew :app:test --tests '*SettingsReferenceTest'
```

### Version of VitePress

The site uses a pinned alpha version of VitePress 2. Version 1.6.4, the last stable one, needs a version of Vite with known
vulnerabilities for which there is no fix. The published site is made of static files, so readers don't run any of this. Change to 2.0
when it is released.
