#!/usr/bin/env bash
# Runs the instrumented tests of app on virtual devices, one device at a time.
#   MILESTONE_DESTINATION  one virtual device to use, instead of all of them
#   MILESTONE_TESTS        class or Class#method names, separated by commas or spaces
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
ADB="${ANDROID_HOME:+$ANDROID_HOME/platform-tools/}adb"
EMULATOR="${ANDROID_HOME:+$ANDROID_HOME/emulator/}emulator"

APP_ID="com.multithreadedllc.prayercards"
BOOT_SECONDS=300
RESULTS="$ANDROID_DIR/app/build/outputs/androidTest-results/connected"
LOG_DIR="$ANDROID_DIR/build/ui-tests"

if [ -n "${MILESTONE_DESTINATION:-}" ]; then
  TARGETS=("$MILESTONE_DESTINATION")
else
  TARGETS=(pp_api36 pp_tablet_api36 pp_fold_api36)
fi

GRADLE_ARGS=(-p "$ANDROID_DIR" :app:connectedDebugAndroidTest)
CLASSES="$(printf '%s' "${MILESTONE_TESTS:-}" | tr ' \n\t' ',,,' | tr -s ',')"
CLASSES="${CLASSES#,}"
CLASSES="${CLASSES%,}"
if [ -n "$CLASSES" ]; then
  GRADLE_ARGS+=("-Pandroid.testInstrumentationRunnerArguments.class=$CLASSES")
fi

# Every target is checked before the first test, so a missing one cannot leave a half-run suite.
AVDS="$("$EMULATOR" -list-avds)" || { echo "ui-tests.sh: cannot list virtual devices" >&2; exit 1; }
missing=0
for target in "${TARGETS[@]}"; do
  if ! grep -qxF -- "$target" <<<"$AVDS"; then
    echo "ui-tests.sh: virtual device '$target' does not exist" >&2
    missing=1
  fi
done
[ "$missing" -eq 0 ] || exit 1

# Only emulator-NNNN serials are read, so a physical device is never addressed.
serial_of() {
  local serial name
  for serial in $("$ADB" devices | awk '$1 ~ /^emulator-[0-9]+$/ { print $1 }'); do
    name="$("$ADB" -s "$serial" emu avd name 2>/dev/null | tr -d '\r' | head -n 1)"
    if [ "$name" = "$1" ]; then
      echo "$serial"
      return 0
    fi
  done
  return 1
}

booted() {
  [ "$("$ADB" -s "$1" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]
}

SERIAL=""
STARTED_PID=""

# Sets SERIAL to the booted emulator of a virtual device, starting one when none runs.
boot() {
  local avd="$1" deadline
  SERIAL="$(serial_of "$avd")"
  if [ -z "$SERIAL" ]; then
    echo "ui-tests.sh: booting $avd (log: $LOG_DIR/$avd.log)"
    mkdir -p "$LOG_DIR"
    # No snapshot, because one saved while a "System UI isn't responding" dialog is up restores it on every start.
    "$EMULATOR" -avd "$avd" -no-snapshot >"$LOG_DIR/$avd.log" 2>&1 &
    STARTED_PID=$!
  fi
  deadline=$((SECONDS + BOOT_SECONDS))
  while [ "$SECONDS" -lt "$deadline" ]; do
    [ -n "$SERIAL" ] || SERIAL="$(serial_of "$avd")"
    if [ -n "$SERIAL" ] && booted "$SERIAL"; then
      return 0
    fi
    if [ -n "$STARTED_PID" ] && ! kill -0 "$STARTED_PID" 2>/dev/null; then
      break
    fi
    sleep 2
  done
  return 1
}

shutdown_started() {
  [ -n "$STARTED_PID" ] || return 0
  # A dead process means the emulator found by name is someone else's.
  if kill -0 "$STARTED_PID" 2>/dev/null; then
    if [ -n "$SERIAL" ] && "$ADB" -s "$SERIAL" emu kill >/dev/null 2>&1; then
      for _ in $(seq 1 60); do
        kill -0 "$STARTED_PID" 2>/dev/null || break
        sleep 1
      done
    fi
    kill "$STARTED_PID" 2>/dev/null
  fi
  wait "$STARTED_PID" 2>/dev/null
  STARTED_PID=""
}
trap shutdown_started EXIT
trap 'exit 130' INT TERM

# Test cases that ran, from the XML files written after the marker.
executed_tests() {
  local xml cases skipped
  xml="$(find "$RESULTS" -name '*.xml' -newer "$1" -exec cat {} + 2>/dev/null)"
  cases="$(grep -o '<testcase ' <<<"$xml" | wc -l)"
  skipped="$(grep -o '<skipped' <<<"$xml" | wc -l)"
  echo $((cases - skipped))
}

run_on() {
  local avd="$1" marker result=0
  boot "$avd" || { echo "ui-tests.sh: $avd did not boot" >&2; return 1; }

  # An install over a build signed with another key is refused, and the tests seed their own data.
  "$ADB" -s "$SERIAL" uninstall "$APP_ID" >/dev/null 2>&1
  "$ADB" -s "$SERIAL" uninstall "$APP_ID.test" >/dev/null 2>&1

  marker="$(mktemp)"
  ANDROID_SERIAL="$SERIAL" "$ANDROID_DIR/gradlew" "${GRADLE_ARGS[@]}" || result=1
  if [ "$(executed_tests "$marker")" -le 0 ]; then
    echo "ui-tests.sh: $avd executed no test" >&2
    result=1
  fi
  rm -f "$marker"
  return "$result"
}

status=0
for target in "${TARGETS[@]}"; do
  echo "ui-tests.sh: testing on $target"
  run_on "$target" || status=1
  shutdown_started
done
exit "$status"
