# MEITREX frontend

Single-page application: React, React Router, Relay, MUI and Tailwind CSS, built
with Vite.

## Development

Requires Node.js 22.22 or newer; pnpm is used in the version named in `package.json`.

```bash
pnpm install
pnpm dev     # http://localhost:3005
```

The dev server also runs relay-compiler, at the start and when a GraphQL document
changes. `pnpm relay` runs it alone, which `pnpm lint` needs in a new checkout.

| Command             | Purpose                                                    |
| ------------------- | ---------------------------------------------------------- |
| `pnpm build`        | relay-compiler and production build                        |
| `pnpm lint`         | ESLint and TypeScript                                      |
| `pnpm check-format` | Prettier                                                   |
| `pnpm test`         | unit tests (`src/**/*.test.ts`), run by Node itself        |
| `pnpm merge-schema` | rebuild `src/schema.graphql` from the backend schema files |

`pnpm merge-schema --check` fails if `src/schema.graphql` is out of date.

## Structure

| Path                 | Content                                                                          |
| -------------------- | -------------------------------------------------------------------------------- |
| `src/routes.tsx`     | all addresses and the page each one shows; a new page is added here              |
| `app/`               | the pages and layouts, in folders named like their address                       |
| `components/`        | everything else that is visible; `ui` and `shell` are shared by all pages        |
| `src/navigation/`    | `Link`, `useRouter`, `useParams` and so on; use it instead of React Router       |
| `office-viewer.html` | sandboxed page that draws Office files ([more](../docs/design/office-viewer.md)) |
| `scripts/vite/`      | small build plugins                                                              |
| `docker/`            | web server of the container                                                      |

Pages are loaded on demand. Import large libraries only from code that is itself
loaded on demand, with `React.lazy` or `import()`.

## Configuration

The settings are read when the container starts, not when the app is built, so
the same image works for every installation. The app gets them as `/config.json`
before it starts. `.env.development` contains the defaults for local development;
override them in `.env.local`.

| Variable                    | Default             | Purpose                                                         |
| --------------------------- | ------------------- | --------------------------------------------------------------- |
| `MEITREX_OIDC_AUTHORITY`    | required            | URL of the OpenID Connect issuer, as reachable from the browser |
| `MEITREX_OIDC_CLIENT_ID`    | `frontend`          | OIDC client                                                     |
| `MEITREX_OIDC_REDIRECT_URL` | origin of the page  | where the provider returns to after login and logout            |
| `MEITREX_GRAPHQL_URL`       | `/graphql`          | GraphQL endpoint, absolute or a path on the same origin         |
| `MEITREX_GRAPHQL_WS_URL`    | GraphQL URL + `-ws` | endpoint for subscriptions                                      |

The container also requires `MEITREX_STORAGE_PUBLIC_ENDPOINT`: the address from
which browsers load files, or `/` if it is the address of the app. The
Content-Security-Policy allows connections to these servers only.

The provider must accept the redirect URL and `/silent-sign-in.html` next to it.

## Look and feel

The [UI guide](../docs/development/ui-guide.md) describes tokens, shared components and the
rules for pages.

`styles/tokens.css` defines all colours, radii and fonts as CSS variables, for
light and dark. Tailwind (`styles/globals.css`) and MUI (`src/theme.ts`) both
read them. Use `bg-surface`, `text-fg-muted`, `border-line` and the MUI palette
instead of fixed colours in components.

## Container image

```bash
docker build -t meitrex-frontend .
docker run -p 3000:3000 --read-only --tmpfs /tmp \
  -e MEITREX_OIDC_AUTHORITY=https://example.org/realms/meitrex \
  -e MEITREX_STORAGE_PUBLIC_ENDPOINT=https://files.example.org meitrex-frontend
```

nginx serves the files on port 3000. It runs with any user id and writes only to
`/tmp`. `docker/nginx.conf` has the rules for caching and the security headers.
Behind a proxy, keep the `Host` header or send `X-Forwarded-Host`: the policy of
the Office viewer names the address of the site. With `X-Forwarded-Proto: https`
nginx tells browsers to use https only (`Strict-Transport-Security`).

`/licenses.txt` has the licences of all libraries. The build collects them.
