#!/usr/bin/env bash
# Takes over a newer engine and model if there are any, one commit each, once they pass the speech check.
# The updates workflow runs this; it also works by hand in a clean checkout.
#
# Needs git, python3, a C compiler, Rust with the Android targets, and the Android NDK.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

if [[ -n "$(git status --porcelain)" ]]; then
  echo "There are uncommitted changes; commit or stash them first." >&2
  exit 1
fi

failed=0

undo() {
  git reset --quiet --hard HEAD
  git clean --quiet -fd app/src/main/assets/model engine
}

take() {
  local part="$1" summary
  if ! summary="$(python3 scripts/update_upstream.py "$part")"; then
    echo "::error::Could not look for a new $part."
    undo
    failed=1
    return
  fi
  if [[ -z "$summary" ]]; then
    echo "The $part is up to date."
    return
  fi
  echo "$summary"
  if { [[ "$part" != engine ]] || scripts/build-engine.sh; } && python3 scripts/check_engine.py; then
    git add -A
    git commit --quiet -m "$summary"
  else
    echo "::error::$summary: it does not build or does not pass the speech check, so it is left out."
    undo
    failed=1
  fi
}

# The engine first: a new model may need it.
take engine
take model
exit "$failed"
