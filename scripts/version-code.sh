#!/usr/bin/env bash
# Prints the Android versionCode of the checked-out commit: the number of commits up to it.
# A later commit always installs over an earlier one, F-Droid offers it, and building a commit again
# gives the same code. main must never be rewritten to fewer commits.

set -euo pipefail

usage() {
  echo "Usage: $(basename "$0")"
}

main() {
  if [[ $# -ne 0 ]]
  then
    usage >&2
    return 2
  fi

  cd "$(dirname "${BASH_SOURCE[0]}")"

  # A shallow clone counts only the commits it has.
  if [[ "$(git rev-parse --is-shallow-repository)" != false ]]
  then
    echo "The versionCode needs the full git history (actions/checkout: fetch-depth: 0)" >&2
    return 1
  fi

  local code
  code="$(git rev-list --count HEAD)"

  # Version 1.0 has code 1.
  if (( code <= 1 ))
  then
    echo "versionCode $code is not above the 1 of version 1.0" >&2
    return 1
  fi

  echo "$code"
}

main "$@"
