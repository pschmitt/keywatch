#!/usr/bin/env bash
# Fails unless the APK updates an installed KeyWatch: it must carry the versionCode of the checked-out
# commit (version-code.sh) and the certificate of version 1.0. Both are read from the built file.

set -euo pipefail

# SHA-256 of the signing certificate. Android refuses an update that is signed with another one.
CERTIFICATE=f1ac0129c533cc80a13ae7d2335505962438817d4fa49df7ddc63162fa36d449

usage() {
  echo "Usage: $(basename "$0") APK"
}

main() {
  if [[ $# -ne 1 ]]
  then
    usage >&2
    return 2
  fi

  local apk="$1" want
  want="$("$(dirname "${BASH_SOURCE[0]}")/version-code.sh")"

  local -a tools
  mapfile -t tools < <(printf '%s\n' "${ANDROID_HOME:?}"/build-tools/* | sort -V)

  local badging code certificates rc=0
  badging="$("${tools[-1]}/aapt2" dump badging "$apk" | sed -n '/^package:/p')"
  code="$(sed -n "s/.* versionCode='\([^']*\)'.*/\1/p" <<< "$badging")"
  certificates="$("${tools[-1]}/apksigner" verify --print-certs "$apk" |
    sed -n 's/^.* certificate SHA-256 digest: //p')"

  if [[ "$code" != "$want" ]]
  then
    echo "::error::$apk: expected versionCode $want, got ${code:-none}" >&2
    rc=1
  fi

  if [[ "$certificates" != "$CERTIFICATE" ]]
  then
    echo "::error::$apk: expected certificate $CERTIFICATE, got ${certificates:-none}" >&2
    rc=1
  fi

  echo "$apk: versionCode ${code:-none}, certificate ${certificates:-none}"
  return "$rc"
}

main "$@"
