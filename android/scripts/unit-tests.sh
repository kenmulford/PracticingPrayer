#!/usr/bin/env bash
# Runs the JVM tests of prayerkit and app. --continue keeps both running; exit non-zero if either fails.
set -uo pipefail

SELF="${BASH_SOURCE[0]}"
case "$SELF" in
  */*) DIR="${SELF%/*}" ;;
  *) DIR="." ;;
esac
ANDROID_DIR="$(cd "$DIR/.." && pwd)"
. "$DIR/common.sh"

"$ANDROID_DIR/gradlew" -p "$ANDROID_DIR" :prayerkit:test :app:testDebugUnitTest --continue
