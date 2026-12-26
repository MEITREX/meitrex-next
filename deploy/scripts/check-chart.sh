#!/usr/bin/env bash
# Lints and renders the chart with every values file in ci/ and validates the result against the Kubernetes schemas.
# Needs helm, kubeconform, jq and python3 with PyYAML. Usage: deploy/scripts/check-chart.sh [kubernetes version]
set -euo pipefail
chart=$(cd "$(dirname "$0")/../helm/meitrex" && pwd)
version=${1:-1.36.0}

cache=${KUBECONFORM_CACHE:-$(mktemp -d)}
for values in "$chart"/ci/*-values.yaml; do
  echo "== $(basename "$values")"
  helm lint --strict --quiet "$chart" --values "$values"
  result=$(helm template release "$chart" --namespace meitrex --kube-version "$version" --values "$values" |
    kubeconform -strict -summary -cache "$cache" -kubernetes-version "$version" \
      -schema-location default \
      -schema-location 'https://raw.githubusercontent.com/datreeio/CRDs-catalog/main/{{.Group}}/{{.ResourceKind}}_{{.ResourceAPIVersion}}.json' \
      -) || { echo "$result" >&2; exit 1; }
  echo "$result"
done

expect_refusal() { # what must not install, and the message it is refused with
  local message=$1; shift
  if output=$(helm template release "$chart" "$@" 2>&1 >/dev/null); then
    echo "Not refused: $*" >&2; exit 1
  fi
  grep -qF "$message" <<< "$output" || { echo "Refused for another reason: $output" >&2; exit 1; }
}
echo "== refused values"
name=(--set hosts.app=learn.example.org)
app=("${name[@]}" --set 'networkPolicy.ingressFrom[0].namespaceSelector.matchLabels.team=ingress')
expect_refusal "hosts.app is required"
expect_refusal "networkPolicy.ingressFrom is required" "${name[@]}"
expect_refusal "not both" "${app[@]}" --set networkPolicy.allowAllIngress=true
expect_refusal "minItems" "${app[@]}" --set-json networkPolicy.dns=[]
expect_refusal "needs programming.builds.allowedImages" "${app[@]}" --set-json 'programming.builds.allowedImages=[],programming.buildAgent.imagePullSecrets=["regcred"]'
expect_refusal "additional properties" "${app[@]}" --set ai.enable=true
expect_refusal "ai.baseUrl" "${app[@]}" --set ai.enabled=true
expect_refusal "core.replicas must be 1" "${app[@]}" --set core.replicas=2
expect_refusal "not both" "${app[@]}" --set gateway.enabled=true
expect_refusal "postgres.external.host" "${app[@]}" --set postgres.enabled=false
expect_refusal "postgres.external.existingSecret" "${app[@]}" --set postgres.enabled=false,postgres.external.host=db

# files/ingress-from.txt says what to write, for the two usual cases
expect_refusal "kubernetes.io/metadata.name: ingress-nginx" "${name[@]}"
expect_refusal "kubernetes.io/metadata.name: envoy-gateway-system" "${name[@]}"

expect() { # what is checked, wanted, found
  [ "$2" = "$3" ] || { printf 'Unexpected %s: %s\ninstead of: %s\n' "$1" "$3" "$2" >&2; exit 1; }
}
render() { helm template release "$chart" "${app[@]}" "$@"; }

# git, /internal, the actuator and Keycloak's own realm: what the outside may reach is a short list
echo "== routes"
paths=$(render --show-only templates/routes.yaml | grep -oE 'path: /\S*' | sort -u | tr '\n' ' ')
expect routes "path: / path: /git path: /graphql path: /graphql-ws path: /keycloak/.well-known path: /keycloak/realms/meitrex path: /keycloak/resources " "$paths"

# In a NetworkPolicy, a rule without "from" or "to" means everybody.
echo "== network policies"
open_rules() { # policy:direction:ports of every rule without peers
  helm template release "$chart" "$@" | python3 -c '
import sys, yaml
for policy in yaml.safe_load_all(sys.stdin):
    if policy and policy["kind"] == "NetworkPolicy":
        for direction, peers in (("ingress", "from"), ("egress", "to")):
            for rule in policy["spec"].get(direction) or []:
                if not rule.get(peers):
                    print(policy["metadata"]["name"], direction, *(p["port"] for p in rule["ports"]), sep=":")' | sort | tr '\n' ' '
}
expect "open rules" "release-meitrex-build-agent:egress:443:6443 release-meitrex-keycloak:egress:443 " "$(open_rules "${app[@]}")"
# the example lets everybody in, and says where everything outside is
expect "open rules with external services" "release-meitrex-core:ingress:8080 release-meitrex-frontend:ingress:3000 " "$(open_rules --values "$chart/ci/external-services-values.yaml")"

# Whoever leaves something open is told so.
notes() { helm install release "$chart" --dry-run=client "$@" | sed -n '/Before real users/,$p'; }
told=$(notes "${name[@]}" --set networkPolicy.allowAllIngress=true,ai.enabled=true,ai.baseUrl=http://llm:4000/v1 \
  --set rustfs.enabled=false,rustfs.external.endpoint=https://s3.example.org,rustfs.external.existingSecret=s3 \
  --set 'keycloak.extraEgress[0].ports[0].port=587')
for part in allowAllIngress "storage (document processing" "ai (core, port 4000)" identityProviders kubernetesApi "keycloak.extraEgress has a rule" "hosts.auth is empty"; do
  grep -qF "$part" <<< "$told" || { echo "The notes don't mention: $part" >&2; exit 1; }
done
expect "notes for an installation that has decided everything" "" "$(notes --values "$chart/ci/external-services-values.yaml" --set networkPolicy.allowAllIngress=false \
  --set 'networkPolicy.ingressFrom[0].namespaceSelector.matchLabels.team=ingress')"

# Limits: settings that are fixed for the installation, with large numbers in full, and properties of the process.
echo "== limits"
config=$(helm template release "$chart" --values "$chart/ci/all-features-values.yaml" --show-only templates/core.yaml |
  sed -n 's/.*SPRING_APPLICATION_JSON, value: \(.*\)}$/\1/p' | jq -r 'fromjson | [."meitrex.settings.pinned[ai.limits.total-tokens-per-day]",
    .meitrex.web."max-parallel-requests", .meitrex.programming.git."max-files", ."meitrex.ai".timeouts.turn] | join(" ")')
expect "limits" "200000000 12 50000 180s" "$config"

echo "== images"
images() { grep -oE '(image|value): "?[a-z0-9./-]+:[A-Za-z0-9.-]+(@sha256:[0-9a-f]{64})?"?$' | grep -E 'image:|busybox' | sed -E 's/^(image|value): //; s/"//g' | sort -u; }
unpinned=$(render | images | grep -v @sha256: | sed 's#.*/##' | tr '\n' ' ')
expect "images without digest" "build-agent:0.0.0 core:0.0.0 docproc:0.0.0 frontend:0.0.0 keycloak-theme:0.0.0 " "$unpinned"
# what the release workflow adds
released=$(mktemp -d)
cp -R "$chart" "$released/meitrex"
digest=sha256:$(printf '%064d' 1)
for image in build-agent core docproc frontend keycloak-theme; do echo "$image: $digest"; done > "$released/meitrex/files/digests.yaml"
render_released() { helm template release "$released/meitrex" "${app[@]}" "$@"; }
expect "images of a release without digest" "" "$(render_released | images | grep -v @sha256: || true)"
expect "digests with another tag" "0" "$(render_released --set image.tag=1.2.3 | grep -c "$digest" || true)"
rm -r "$released"

# Lecturers add members by address: only where Keycloak confirms addresses, users may change their own.
echo "== realm"
realm=$chart/files/realm.json
profile() { jq -r '.components["org.keycloak.userprofile.UserProfileProvider"][0].config["kc.user.profile.config"][0] | fromjson | .attributes[] | select(.name == "email") | .permissions.edit | join(" ")' "$realm"; }
# shellcheck disable=SC2016
expect "editors of the e-mail address" 'admin ${MEITREX_EMAIL_EDITOR:admin}' "$(profile)"
# shellcheck disable=SC2016
expect "check of addresses" '${MEITREX_REGISTRATION:false} ${MEITREX_REGISTRATION:false} true' "$(jq -r '"\(.registrationAllowed) \(.verifyEmail) \(.revokeRefreshToken)"' "$realm")"
# Keycloak ignores "temporary" passwords in a realm file
# shellcheck disable=SC2016
expect "first step of the administrator" '${MEITREX_SUPER_USER_ACTION:UPDATE_PASSWORD}' "$(jq -r '.users[] | select(.credentials) | .requiredActions | join(" ")' "$realm")"
editor() { render "$@" --show-only templates/keycloak.yaml | grep -oE 'MEITREX_(REGISTRATION|EMAIL_EDITOR), value: "?[a-z]+' | sed 's/.*[ "]//' | tr '\n' ' '; }
expect "right to change the address" "false admin " "$(editor)"
expect "right to change the address with registration" "true user " "$(editor --set keycloak.registration=true)"
echo ok
