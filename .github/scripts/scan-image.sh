#!/usr/bin/env bash
# Looks for known holes in the packages of an image, only those with a fixed version. Exceptions: .grype.yaml
# Usage: scan-image.sh <image in a registry, or file of "docker save"> <severity that fails: high|critical> [SARIF file]
set -euo pipefail
image=$1 severity=$2 report=${3:-}
grype=anchore/grype:v0.124.0@sha256:4a04a5aa499cf7b31034a7a64adc098d642ab35b76535db878503dfacf8e9a77
options=(--config /.grype.yaml --only-fixed --fail-on "$severity" --output table)
mounts=(--volume "$PWD/.grype.yaml:/.grype.yaml:ro")
if [ -f "$image" ]; then
  mounts+=(--volume "$(realpath "$image"):/image.tar:ro")
  source=docker-archive:/image.tar
else
  credentials=${DOCKER_CONFIG:-$HOME/.docker}
  if [ -d "$credentials" ]; then mounts+=(--volume "$credentials:/docker:ro"); fi
  source=registry:$image
fi
if [ -n "$report" ]; then
  mounts+=(--volume "$(dirname "$(realpath "$report")"):/out")
  options+=(--output "sarif=/out/$(basename "$report")")
fi
# as the caller, who can read the credentials and shall own the report
docker run --rm --user "$(id -u):$(id -g)" --tmpfs /tmp:mode=1777 --env HOME=/tmp --env DOCKER_CONFIG=/docker \
  "${mounts[@]}" "$grype" "$source" "${options[@]}"
