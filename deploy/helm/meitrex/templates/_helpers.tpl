{{/* ------------------------------------------------------------------ names */}}

{{- define "meitrex.name" -}}
{{- .Values.nameOverride | default .Chart.Name | trunc 40 | trimSuffix "-" -}}
{{- end -}}

{{- define "meitrex.fullname" -}}
{{- if .Values.fullnameOverride -}}
{{- .Values.fullnameOverride | trunc 40 | trimSuffix "-" -}}
{{- else if contains (include "meitrex.name" .) .Release.Name -}}
{{- .Release.Name | trunc 40 | trimSuffix "-" -}}
{{- else -}}
{{- printf "%s-%s" .Release.Name (include "meitrex.name" .) | trunc 40 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}

{{/* (list $ "core") */}}
{{- define "meitrex.componentName" -}}
{{- printf "%s-%s" (include "meitrex.fullname" (index . 0)) (index . 1) -}}
{{- end -}}

{{- define "meitrex.selectorLabels" -}}
app.kubernetes.io/name: {{ include "meitrex.name" (index . 0) }}
app.kubernetes.io/instance: {{ (index . 0).Release.Name }}
app.kubernetes.io/component: {{ index . 1 }}
{{- end -}}

{{/* For metadata only: version labels on pods would restart the database with every release. (list $ "core") */}}
{{- define "meitrex.labels" -}}
{{ include "meitrex.selectorLabels" . }}
app.kubernetes.io/part-of: meitrex
app.kubernetes.io/version: {{ (index . 0).Values.image.tag | default (index . 0).Chart.AppVersion | quote }}
app.kubernetes.io/managed-by: {{ (index . 0).Release.Service }}
helm.sh/chart: {{ printf "%s-%s" (index . 0).Chart.Name (index . 0).Chart.Version | replace "+" "_" }}
{{- with (index . 0).Values.commonLabels }}
{{ toYaml . }}
{{- end }}
{{- end -}}

{{/* metadata of a namespaced resource. (list $ "core" [name]) */}}
{{- define "meitrex.metadata" -}}
name: {{ if gt (len .) 2 }}{{ index . 2 }}{{ else }}{{ include "meitrex.componentName" . }}{{ end }}
namespace: {{ (index . 0).Release.Namespace }}
labels:
  {{- include "meitrex.labels" . | nindent 2 }}
{{- end -}}

{{/* ------------------------------------------------------------------ pods */}}

{{/* One of our images. A released chart has files/digests.yaml with the images it was tested with; they count as long as
     nobody asks for another tag. (list $ .Values.core.image) */}}
{{- define "meitrex.image" -}}
{{- $root := index . 0 -}}{{- $image := index . 1 -}}
{{- $tag := $image.tag | default $root.Values.image.tag -}}
{{- $ref := printf "%s/%s:%s" $root.Values.image.registry $image.name ($tag | default $root.Chart.AppVersion) -}}
{{- $digest := $image.digest -}}
{{- if not (or $digest $tag) }}{{- $digest = index ($root.Files.Get "files/digests.yaml" | fromYaml) $image.name -}}{{- end -}}
{{- with $digest }}{{- $ref = printf "%s@%s" $ref . -}}{{- end -}}
{{- $ref -}}
{{- end -}}

{{/* Fields every pod of ours has. (list $ uid) */}}
{{- define "meitrex.podSpec" -}}
{{- $root := index . 0 -}}
automountServiceAccountToken: false
serviceAccountName: {{ include "meitrex.fullname" $root }}
enableServiceLinks: false
securityContext:
  runAsNonRoot: true
  runAsUser: {{ index . 1 }}
  runAsGroup: {{ index . 1 }}
  fsGroup: {{ index . 1 }}
  fsGroupChangePolicy: OnRootMismatch
  seccompProfile: {type: RuntimeDefault}
{{- with $root.Values.imagePullSecrets }}
imagePullSecrets:
  {{- toYaml . | nindent 2 }}
{{- end }}
{{- with $root.Values.nodeSelector }}
nodeSelector:
  {{- toYaml . | nindent 2 }}
{{- end }}
{{- with $root.Values.tolerations }}
tolerations:
  {{- toYaml . | nindent 2 }}
{{- end }}
{{- end -}}

{{- define "meitrex.containerSecurity" -}}
securityContext:
  allowPrivilegeEscalation: false
  readOnlyRootFilesystem: true
  capabilities: {drop: [ALL]}
{{- end -}}

{{/* Two replicas on different nodes where possible. (list $ "frontend") */}}
{{- define "meitrex.spread" -}}
topologySpreadConstraints:
  - maxSkew: 1
    topologyKey: kubernetes.io/hostname
    whenUnsatisfiable: ScheduleAnyway
    labelSelector:
      matchLabels:
        {{- include "meitrex.selectorLabels" . | nindent 8 }}
{{- end -}}

{{/* storageClassName line. (list $ own) */}}
{{- define "meitrex.storageClass" -}}
{{- with (index . 1) | default (index . 0).Values.storageClass }}
storageClassName: {{ . | quote }}
{{- end }}
{{- end -}}

{{/* ------------------------------------------------------------------ secrets */}}

{{- define "meitrex.secretName" -}}
{{- .Values.secrets.existingSecret | default (include "meitrex.fullname" .) -}}
{{- end -}}

{{/*
The content of the chart's Secret as JSON: values.secrets.values, else what the cluster has, else generated.
Kept in .Values for the rest of the rendering, so that the checksums and the Secret agree.
*/}}
{{- define "meitrex.secretData" -}}
{{- if not (hasKey .Values "_secretData") -}}
  {{- $old := dict -}}
  {{- with (lookup "v1" "Secret" .Release.Namespace (include "meitrex.fullname" .)) -}}
    {{- range $k, $v := .data }}{{- $_ := set $old $k ($v | b64dec) -}}{{- end -}}
  {{- end -}}
  {{- $given := .Values.secrets.values -}}
  {{- $data := dict -}}
  {{- $generated := list "postgres-password" "storage-access-key" "storage-secret-key" -}}
  {{- if .Values.postgres.enabled }}{{- $generated = append $generated "postgres-admin-password" -}}{{- end -}}
  {{- if .Values.keycloak.enabled }}{{- $generated = concat $generated (list "keycloak-db-password" "keycloak-admin-password" "super-user-password") -}}{{- end -}}
  {{- $generated = append $generated "keycloak-client-secret" -}}
  {{- if .Values.docproc.enabled }}{{- $generated = append $generated "docproc-token" -}}{{- end -}}
  {{- if .Values.programming.enabled }}{{- $generated = append $generated "build-agent-secret" -}}{{- end -}}
  {{- range $generated -}}
    {{- $_ := set $data . (index $given . | default (index $old .) | default (randAlphaNum 40)) -}}
  {{- end -}}
  {{- if .Values.programming.enabled -}}
    {{- $_ := set $data "git-token-key" (index $given "git-token-key" | default (index $old "git-token-key") | default (randBytes 32)) -}}
  {{- end -}}
  {{- $_ := set $data "ai-api-key" (index $given "ai-api-key" | default (index $old "ai-api-key") | default "") -}}
  {{- /* parts that are switched off for a while keep their credentials, and further keys can be added */ -}}
  {{- $_ := set .Values "_secretData" (merge $data $given $old) -}}
{{- end -}}
{{- .Values._secretData | toJson -}}
{{- end -}}

{{/* env entry from a secret. (list "ENV_NAME" "secret" "key") */}}
{{- define "meitrex.secretEnv" -}}
- name: {{ index . 0 }}
  valueFrom:
    secretKeyRef: {name: {{ index . 1 | quote }}, key: {{ index . 2 | quote }}}
{{- end -}}

{{/* Restarts a pod when the chart's Secret changes. The Secret of an operator is not ours to watch. */}}
{{- define "meitrex.secretChecksum" -}}
{{- if not .Values.secrets.existingSecret -}}
checksum/secret: {{ include "meitrex.secretData" . | sha256sum }}
{{- end -}}
{{- end -}}

{{/* ------------------------------------------------------------------ addresses */}}

{{- define "meitrex.publicUrl" -}}
{{- printf "%s://%s" .Values.scheme .Values.hosts.app -}}
{{- end -}}

{{- define "meitrex.filesHost" -}}
{{- .Values.hosts.files | default (printf "files.%s" (regexReplaceAll ":[0-9]+$" .Values.hosts.app "")) -}}
{{- end -}}

{{- define "meitrex.authHost" -}}
{{- .Values.hosts.auth | default .Values.hosts.app -}}
{{- end -}}

{{- define "meitrex.storageEndpoint" -}}
{{- if .Values.rustfs.enabled -}}
http://{{ include "meitrex.componentName" (list . "rustfs") }}:9000
{{- else -}}
{{- .Values.rustfs.external.endpoint | trimSuffix "/" -}}
{{- end -}}
{{- end -}}

{{- define "meitrex.storagePublicEndpoint" -}}
{{- if .Values.rustfs.enabled -}}
{{- printf "%s://%s" .Values.scheme (include "meitrex.filesHost" .) -}}
{{- else -}}
{{- .Values.rustfs.external.publicEndpoint | default .Values.rustfs.external.endpoint | trimSuffix "/" -}}
{{- end -}}
{{- end -}}

{{/* "/" becomes "", so that paths can be appended. */}}
{{- define "meitrex.keycloakPath" -}}
{{- .Values.keycloak.path | trimSuffix "/" -}}
{{- end -}}

{{- define "meitrex.keycloakPublicUrl" -}}
{{- if .Values.keycloak.enabled -}}
{{- printf "%s://%s%s" .Values.scheme (include "meitrex.authHost" .) (include "meitrex.keycloakPath" .) -}}
{{- else -}}
{{- .Values.keycloak.external.url | trimSuffix "/" -}}
{{- end -}}
{{- end -}}

{{/* Keycloak as the core reaches it: inside the cluster if it is ours. */}}
{{- define "meitrex.keycloakInternalUrl" -}}
{{- if .Values.keycloak.enabled -}}
http://{{ include "meitrex.componentName" (list . "keycloak") }}:8080{{ include "meitrex.keycloakPath" . }}
{{- else -}}
{{- .Values.keycloak.external.url | trimSuffix "/" -}}
{{- end -}}
{{- end -}}

{{- define "meitrex.issuer" -}}
{{- printf "%s/realms/%s" (include "meitrex.keycloakPublicUrl" .) .Values.keycloak.realm -}}
{{- end -}}

{{- define "meitrex.buildNamespace" -}}
{{- .Values.programming.buildAgent.namespace | default (printf "%s-builds" (include "meitrex.fullname" .)) -}}
{{- end -}}

{{/* Port of a URL, for network policies. */}}
{{- define "meitrex.urlPort" -}}
{{- $u := urlParse . -}}
{{- $port := regexFind ":[0-9]+$" $u.host | trimPrefix ":" -}}
{{- $port | default (ternary "80" "443" (eq $u.scheme "http")) -}}
{{- end -}}

{{/* Egress rule for name resolution. */}}
{{- define "meitrex.dnsEgress" -}}
to:
  {{- toYaml .Values.networkPolicy.dns | nindent 2 }}
ports:
  - {protocol: UDP, port: 53}
  - {protocol: TCP, port: 53}
  - {protocol: UDP, port: 5353}
  - {protocol: TCP, port: 5353}
{{- end -}}

{{/* Egress rule for a service outside of this release, any address if it isn't named. (list peers port...) */}}
{{- define "meitrex.externalEgress" -}}
{{- with index . 0 }}
to:
  {{- toYaml . | nindent 2 }}
{{- end }}
ports:
  {{- range rest . }}
  - {protocol: TCP, port: {{ . | int }}}
  {{- end }}
{{- end -}}

{{/* What the outside may reach, as a JSON list: the single source of Ingress and HTTPRoutes.
     /internal and the actuator (own port) are left out on purpose. */}}
{{- define "meitrex.routes" -}}
{{- $core := include "meitrex.componentName" (list . "core") -}}
{{- $app := regexReplaceAll ":[0-9]+$" .Values.hosts.app "" -}}
{{- $paths := list
      (dict "path" "/graphql" "service" $core "port" 8080)
      (dict "path" "/graphql-ws" "service" $core "port" 8080)
      (dict "path" "/" "service" (include "meitrex.componentName" (list . "frontend")) "port" 3000) -}}
{{- $routes := list (dict "name" "app" "host" $app "paths" $paths) -}}
{{- if .Values.programming.enabled -}}
{{- $routes = append $routes (dict "name" "git" "host" $app "paths" (list (dict "path" "/git" "service" $core "port" 8080))) -}}
{{- end -}}
{{- if .Values.keycloak.enabled -}}
{{- $kc := include "meitrex.componentName" (list . "keycloak") -}}
{{- $base := include "meitrex.keycloakPath" . -}}
{{- $paths := list -}}
{{- /* without the realm "master", whose only user is the administrator of Keycloak */ -}}
{{- range ternary (list "/") (list (printf "/realms/%s" .Values.keycloak.realm) "/resources" "/.well-known") .Values.keycloak.exposeAdmin -}}
{{- $paths = append $paths (dict "path" (printf "%s%s" $base . | trimSuffix "/" | default "/") "service" $kc "port" 8080) -}}
{{- end -}}
{{- $routes = append $routes (dict "name" "auth" "host" (regexReplaceAll ":[0-9]+$" (include "meitrex.authHost" .) "") "paths" $paths) -}}
{{- end -}}
{{- if .Values.rustfs.enabled -}}
{{- $paths := list (dict "path" "/" "service" (include "meitrex.componentName" (list . "rustfs")) "port" 9000) -}}
{{- $routes = append $routes (dict "name" "files" "host" (regexReplaceAll ":[0-9]+$" (include "meitrex.filesHost" .) "") "paths" $paths) -}}
{{- end -}}
{{- $routes | toJson -}}
{{- end -}}
