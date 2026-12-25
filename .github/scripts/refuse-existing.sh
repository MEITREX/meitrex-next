#!/usr/bin/env bash
# Fails if one of the named images or charts exists already, or if the registry does not say clearly that it doesn't.
set -euo pipefail
for reference in "$@"; do
  if answer=$(docker buildx imagetools inspect "$reference" 2>&1); then
    echo "::error::$reference exists already. A published version is never replaced: release the next one."
    exit 1
  fi
  # the registry answers "denied" for a package that nobody has published yet
  grep -qiE 'not found|denied|name unknown' <<< "$answer" || { echo "::error::Can't tell whether $reference exists: $answer"; exit 1; }
  echo "$reference is free"
done
