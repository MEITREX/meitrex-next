#!/bin/sh
# Writes the settings from the environment into /config.json, which the app
# reads before it starts, and starts nginx. The development server does the
# same in scripts/vite/runtimeConfig.ts.
set -eu
umask 022

fail() {
  echo "MEITREX frontend: $1" >&2
  exit 1
}

trim() {
  printf '%s' "$1" | sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//'
}

has_control_characters() {
  [ "$(printf '%s' "$1" | tr -d '\000-\037\177')" != "$1" ]
}

# add <name in the file> <name of the variable> <value>
settings=
add() {
  [ -n "$3" ] || return 0
  if has_control_characters "$3"; then
    fail "$2 must be a single line without control characters."
  fi
  escaped=$(printf '%s' "$3" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g')
  settings="$settings${settings:+,}\"$1\":\"$escaped\""
}

# Origin of an absolute address; nothing for a path on this site. Goes into the
# configuration of nginx, so anything unusual is refused.
# source_of <name of the variable> <value> <allowed schemes>
source_of() {
  case $2 in
    "" | /*) return 0 ;;
  esac
  origin=$(printf '%s' "$2" |
    sed -nE "s#^(($3)://([A-Za-z0-9.-]+|\[[0-9A-Fa-f:]+\])(:[0-9]+)?)([/?].*)?\$#\1#p")
  [ -n "$origin" ] || fail "$1 is not a valid address: $2"
  printf '%s' "$origin"
}

authority=$(trim "${MEITREX_OIDC_AUTHORITY:-}")
client=$(trim "${MEITREX_OIDC_CLIENT_ID:-}")
redirect=$(trim "${MEITREX_OIDC_REDIRECT_URL:-}")
graphql=$(trim "${MEITREX_GRAPHQL_URL:-}")
graphql_ws=$(trim "${MEITREX_GRAPHQL_WS_URL:-}")
storage=$(trim "${MEITREX_STORAGE_PUBLIC_ENDPOINT:-}")

[ -n "$authority" ] || fail "MEITREX_OIDC_AUTHORITY is not set. It must be the URL of the OpenID Connect issuer, e.g. https://example.org/keycloak/realms/meitrex"
[ -n "$storage" ] || fail "MEITREX_STORAGE_PUBLIC_ENDPOINT is not set. It must be the address from which browsers load files, e.g. https://files.example.org, or / if that is the address of this site."
graphql=${graphql:-/graphql}

add graphqlUrl MEITREX_GRAPHQL_URL "$graphql"
add graphqlWsUrl MEITREX_GRAPHQL_WS_URL "$graphql_ws"
add oidcAuthority MEITREX_OIDC_AUTHORITY "$authority"
add oidcClientId MEITREX_OIDC_CLIENT_ID "${client:-frontend}"
add oidcRedirectUrl MEITREX_OIDC_REDIRECT_URL "$redirect"

sign_in_source=$(source_of MEITREX_OIDC_AUTHORITY "$authority" "https?")
[ -n "$sign_in_source" ] || fail "MEITREX_OIDC_AUTHORITY must be an absolute URL."
graphql_source=$(source_of MEITREX_GRAPHQL_URL "$graphql" "https?")
# without an address of its own, subscriptions use the GraphQL address
ws_source=$(source_of MEITREX_GRAPHQL_WS_URL "${graphql_ws:-$graphql}" "https?|wss?" | sed 's/^http/ws/')
storage_source=$(source_of MEITREX_STORAGE_PUBLIC_ENDPOINT "$storage" "https?")

mkdir -p /tmp/meitrex
printf '{%s}\n' "$settings" >/tmp/meitrex/config.json
cat >/tmp/meitrex/sources.conf <<EOF
map "" \$sign_in_source { default "$sign_in_source"; }
map "" \$storage_source { default "$storage_source"; }
map "" \$app_sources { default "$sign_in_source $graphql_source $ws_source $storage_source"; }
EOF

exec nginx -c /etc/meitrex/nginx.conf -g "daemon off;"
