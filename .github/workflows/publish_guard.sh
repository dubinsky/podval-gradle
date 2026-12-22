#!/usr/bin/env bash
# Shared checks for publish-library.yaml.
# The guard job and the publish job both run this file from job.workflow_sha.
# The publish job re-runs the checks because environment approval can sit
# between the jobs.
#
# action stays a string: workflow_call inputs cannot use type: choice.
# choice is workflow_dispatch-only. Callers may still pass any string.
set -euo pipefail

mode="${1:-}"

check_inputs() {
  test "$GITHUB_EVENT_NAME" = workflow_dispatch
  test "$GITHUB_REF" = refs/heads/master
  case "$ACTION" in
    upload|publish|portal) ;;
    *) echo "::error::action must be upload, publish, or portal"; exit 1 ;;
  esac
  if [[ ! "$TAG" =~ ^v[0-9]+(\.[0-9]+)+$ ]]; then
    echo "::error::tag must be v and dotted numeric components"
    exit 1
  fi
  if [[ "$ACTION" == publish ]]; then
    if [[ ! "$DEPLOYMENT_ID" =~ ^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$ ]]; then
      echo "::error::publish requires a Central deployment id"
      exit 1
    fi
  fi
}

check_tag() {
  test "$(git cat-file -t "refs/tags/${TAG}")" = tag
  peeled="$(git rev-parse "refs/tags/${TAG}^{}")"
  test "$(git rev-parse HEAD)" = "$peeled"
  git rev-parse --verify refs/remotes/origin/master >/dev/null
  git merge-base --is-ancestor "$peeled" refs/remotes/origin/master
  if [[ "$ACTION" == portal ]]; then
    key=version_plugin
  else
    key=version
  fi
  expected="${TAG#v}"
  set +e
  value="$(git show "HEAD:gradle.properties" | gawk -F= -v key="$key" '
    /^[[:space:]]*#/ { next }
    {
      k = $1
      gsub(/\r/, "", k)
      gsub(/^[[:space:]]+|[[:space:]]+$/, "", k)
      if (k == key) {
        v = substr($0, index($0, "=") + 1)
        gsub(/\r/, "", v)
        gsub(/^[[:space:]]+|[[:space:]]+$/, "", v)
        print v
        n++
      }
    }
    END { if (n != 1) exit 1 }
  ')"
  property_status=$?
  set -e
  if [[ "$property_status" -ne 0 ]]; then
    echo "::error::${key} must appear once in gradle.properties on this commit"
    exit 1
  fi
  if [[ "$value" != "$expected" ]]; then
    echo "::error::${key} is '${value}', tag requires '${expected}'"
    exit 1
  fi
}

case "$mode" in
  inputs) check_inputs ;;
  tag) check_tag ;;
  *)
    echo "::error::publish_guard.sh mode must be inputs or tag"
    exit 1
    ;;
esac
