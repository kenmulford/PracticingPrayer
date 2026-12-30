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
. "$DIR/common.sh"

APP_ID="com.multithreadedllc.prayercards"
# The tests that end the app's process are a module of their own, under this package.
END_PACKAGE="$APP_ID.processdeath"
BOOT_SECONDS=300
APP_RESULTS="$ANDROID_DIR/app/build/outputs/androidTest-results/connected"
END_RESULTS="$ANDROID_DIR/processdeath/build/outputs/androidTest-results/connected"
LOG_DIR="$ANDROID_DIR/build/ui-tests"

if [ -n "${MILESTONE_DESTINATION:-}" ]; then
  TARGETS=("$MILESTONE_DESTINATION")
else
  TARGETS=(pp_api36 pp_tablet_api36 pp_fold_api36)
fi

CLASSES="$(printf '%s' "${MILESTONE_TESTS:-}" | tr ' \n\t' ',,,' | tr -s ',')"
CLASSES="${CLASSES#,}"
CLASSES="${CLASSES%,}"
APP_CLASSES=""
END_CLASSES=""
for class in ${CLASSES//,/ }; do
  case "$class" in
    "$END_PACKAGE".*) END_CLASSES="${END_CLASSES:+$END_CLASSES,}$class" ;;
    *) APP_CLASSES="${APP_CLASSES:+$APP_CLASSES,}$class" ;;
  esac
done

# Every target is checked before the first test, so a missing one cannot leave a half-run suite.
AVDS="$("$EMULATOR" -list-avds)" || { echo "ui-tests.sh: cannot list virtual devices" >&2; exit 1; }
missing=0
for target in "${TARGETS[@]}"; do
  if ! grep -qxF -- "$target" <<<"$AVDS"; then
    echo "ui-tests.sh: virtual device '$target' does not exist, see android/scripts/create-avds.sh" >&2
    missing=1
  fi
done
[ "$missing" -eq 0 ] || exit 1

# Sets SERIAL to the booted emulator of a virtual device, starting one when none runs.
boot() {
  local avd="$1" deadline
  SERIAL="$(serial_of "$avd")"
  if [ -z "$SERIAL" ]; then
    echo "ui-tests.sh: booting $avd (log: $LOG_DIR/$avd.log)"
    mkdir -p "$LOG_DIR"
    start_emulator "$avd" "$LOG_DIR/$avd.log"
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

trap shutdown_started EXIT
trap 'exit 130' INT TERM

# Test cases that ran, from the XML files under a results directory written after the marker.
executed_tests() {
  local xml cases skipped
  xml="$(find "$1" -name '*.xml' -newer "$2" -exec cat {} + 2>/dev/null)"
  cases="$(grep -o '<testcase ' <<<"$xml" | wc -l)"
  skipped="$(grep -o '<skipped' <<<"$xml" | wc -l)"
  echo $((cases - skipped))
}

# Runs one module's tests, those of its classes when any are named, on the booted device.
run_module() {
  local avd="$1" task="$2" results="$3" classes="$4" marker result=0
  local args=(-p "$ANDROID_DIR" "$task")
  [ -z "$classes" ] || args+=("-Pandroid.testInstrumentationRunnerArguments.class=$classes")

  # An install over a build signed with another key is refused, the tests seed their own data, and those
  # that end the process start from an app that holds none.
  "$ADB" -s "$SERIAL" uninstall "$APP_ID" >/dev/null 2>&1
  "$ADB" -s "$SERIAL" uninstall "$APP_ID.test" >/dev/null 2>&1
  "$ADB" -s "$SERIAL" uninstall "$END_PACKAGE" >/dev/null 2>&1

  marker="$(mktemp)"
  ANDROID_SERIAL="$SERIAL" "$ANDROID_DIR/gradlew" "${args[@]}" || result=1
  if [ "$(executed_tests "$results" "$marker")" -le 0 ]; then
    echo "ui-tests.sh: $avd executed no test of $task" >&2
    result=1
  fi
  rm -f "$marker"
  return "$result"
}

run_on() {
  local avd="$1" result=0
  boot "$avd" || { echo "ui-tests.sh: $avd did not boot" >&2; return 1; }

  if [ -z "$CLASSES" ] || [ -n "$APP_CLASSES" ]; then
    run_module "$avd" :app:connectedDebugAndroidTest "$APP_RESULTS" "$APP_CLASSES" || result=1
  fi
  if [ -z "$CLASSES" ] || [ -n "$END_CLASSES" ]; then
    run_module "$avd" :processdeath:connectedDebugAndroidTest "$END_RESULTS" "$END_CLASSES" || result=1
  fi
  return "$result"
}

status=0
for target in "${TARGETS[@]}"; do
  echo "ui-tests.sh: testing on $target"
  run_on "$target" || status=1
  shutdown_started
done
exit "$status"
