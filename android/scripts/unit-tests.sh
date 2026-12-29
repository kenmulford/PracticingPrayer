#!/usr/bin/env bash
# Runs the JVM tests of prayerkit and app. --continue keeps both running; exit non-zero if either fails.
set -uo pipefail

SELF="${BASH_SOURCE[0]}"
case "$SELF" in
  */*) DIR="${SELF%/*}" ;;
  *) DIR="." ;;
esac
ANDROID_DIR="$(cd "$DIR/.." && pwd)"

# This Mac's SDK and JDK. A value already set, as on a CI runner, wins.
if [ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Library/Developer/Android/sdk" ]; then
  export ANDROID_HOME="$HOME/Library/Developer/Android/sdk"
fi
if [ -z "${JAVA_HOME:-}" ] && [ -d "$HOME/Library/Developer/Android/jdk" ]; then
  export JAVA_HOME="$HOME/Library/Developer/Android/jdk"
fi

"$ANDROID_DIR/gradlew" -p "$ANDROID_DIR" :prayerkit:test :app:testDebugUnitTest --continue
