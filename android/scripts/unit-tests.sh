#!/usr/bin/env bash
# Runs the JVM tests and Android lint of prayerkit and app. --continue keeps every task running;
# exit non-zero if a test fails or lint reports an error.
set -uo pipefail

SELF="${BASH_SOURCE[0]}"
case "$SELF" in
  */*) DIR="${SELF%/*}" ;;
  *) DIR="." ;;
esac
ANDROID_DIR="$(cd "$DIR/.." && pwd)"
. "$DIR/common.sh"

"$ANDROID_DIR/gradlew" -p "$ANDROID_DIR" :prayerkit:test :app:testDebugUnitTest :prayerkit:lint :app:lintDebug --continue
