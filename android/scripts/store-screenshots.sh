#!/usr/bin/env bash
# Captures the Play Store images of the native app into screenshots/android at the repository root, on the
# three virtual devices of the UI tests. The images and their data: docs/plans/UX-22-android-screenshots.md.
set -uo pipefail

SELF="${BASH_SOURCE[0]}"
case "$SELF" in
  */*) DIR="${SELF%/*}" ;;
  *) DIR="." ;;
esac
ANDROID_DIR="$(cd "$DIR/.." && pwd)"
ROOT="$(cd "$ANDROID_DIR/.." && pwd)"
. "$DIR/common.sh"

APP_ID="com.multithreadedllc.prayercards"
APK="$ANDROID_DIR/app/build/outputs/apk/debug/app-debug.apk"
TEST_APK="$ANDROID_DIR/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
OUTPUT="$ROOT/screenshots/android"
LOG_DIR="$ANDROID_DIR/build/store-screenshots"
BOOT_SECONDS=300
# Play's limit for one image is 8 MB.
MAX_BYTES=8000000

# Set, virtual device, fold state, width and height in the device's natural orientation, density.
SETS=(
  "phone pp_api36 - 1080 1920 420"
  "tablet-7 pp_tablet_api36 - 1920 1080 288"
  "tablet-10 pp_tablet_api36 - 2560 1440 320"
  "foldable-1x1 pp_fold_api36 OPENED 2106 2106 390"
  "foldable-4x3 pp_fold_api36 OPENED 2688 2016 480"
  "foldable-outer pp_fold_api36 CLOSED 1260 2016 480"
)

fail() {
  echo "store-screenshots.sh: $1" >&2
  exit 1
}

# The names that a set holds under light or dark, in the order StoreScreenshots captures them.
screens() {
  case "$1:$2" in
    phone:light | foldable-outer:light) echo "01-home 02-collection 03-card 04-prayers 05-prayer 06-prayer-time 07-tags 08-quick-add" ;;
    phone:dark | foldable-outer:dark) echo "02-collection 06-prayer-time" ;;
    *:light) echo "01-home 02-collection 03-card 05-prayer 06-prayer-time 07-tags 08-quick-add" ;;
    *:dark) echo "03-card 06-prayer-time" ;;
  esac
}

# Every device command names the emulator, so that a physical device is never addressed.
device() {
  "$ADB" -s "$SERIAL" "$@"
}

wake() {
  device shell input keyevent KEYCODE_WAKEUP >/dev/null
  device shell wm dismiss-keyguard >/dev/null
}

# Sets SERIAL to the booted emulator of a virtual device, starting one when none runs.
boot() {
  local avd="$1" deadline
  SERIAL="$(serial_of "$avd")"
  if [ -z "$SERIAL" ]; then
    echo "store-screenshots.sh: booting $avd (log: $LOG_DIR/$avd.log)"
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

# What the device in use held before this script, empty while none is in use.
IN_USE=""
SAVED_NIGHT=""
SAVED_AUTO_ROTATION=""
SAVED_ROTATION=""
SAVED_DEMO=""
SAVED_FOLD=""
# The window of the set in use, empty while this script has not changed it.
SAVED_SIZE=""
SAVED_DENSITY=""

setting() {
  device shell settings get "$1" "$2" | tr -d '\r'
}

# put_setting <namespace> <name> <value as setting printed it>
put_setting() {
  case "$3" in
    "") ;;
    null) device shell settings delete "$1" "$2" >/dev/null ;;
    *) device shell settings put "$1" "$2" "$3" >/dev/null ;;
  esac
}

fold_state() {
  device shell cmd device_state print-state | tr -cd '0-9'
}

save_device() {
  SAVED_NIGHT="$(device shell cmd uimode night | tr -d '\r')"
  SAVED_NIGHT="${SAVED_NIGHT##*: }"
  SAVED_AUTO_ROTATION="$(setting system accelerometer_rotation)"
  SAVED_ROTATION="$(setting system user_rotation)"
  SAVED_DEMO="$(setting global sysui_demo_allowed)"
  SAVED_FOLD=""
  IN_USE=1
}

# Holds a foldable CLOSED or OPENED.
hold() {
  local id
  [ -n "$SAVED_FOLD" ] || SAVED_FOLD="$(fold_state)"
  id="$(device shell cmd device_state print-states | sed -n "s/.*identifier=\([0-9]*\), name='$1'.*/\1/p" | head -n 1)"
  [ -n "$id" ] || return 1
  device shell cmd device_state state "$id" >/dev/null || return 1
  for _ in $(seq 1 20); do
    if [ "$(fold_state)" = "$id" ]; then
      # The sleep that a fold brings can land after the state has changed.
      sleep 3
      wake
      return 0
    fi
    sleep 1
  done
  return 1
}

restore_fold() {
  [ -n "$SAVED_FOLD" ] || return 0
  device shell cmd device_state state reset >/dev/null
  for _ in $(seq 1 5); do
    [ "$(fold_state)" = "$SAVED_FOLD" ] && break
    sleep 1
  done
  # Another state after the reset means that one had been asked for before this script ran.
  [ "$(fold_state)" = "$SAVED_FOLD" ] || device shell cmd device_state state "$SAVED_FOLD" >/dev/null
  sleep 3
  wake
  SAVED_FOLD=""
}

# set_window <width> <height> <density>
set_window() {
  SAVED_SIZE="$(device shell wm size | tr -d '\r' | sed -n 's/^Override size: //p')"
  SAVED_SIZE="${SAVED_SIZE:-reset}"
  SAVED_DENSITY="$(device shell wm density | tr -d '\r' | sed -n 's/^Override density: //p')"
  SAVED_DENSITY="${SAVED_DENSITY:-reset}"
  device shell wm size "$1x$2" >/dev/null && device shell wm density "$3" >/dev/null
}

# A foldable keeps a size and a density for each of its screens, so this runs before the fold state changes.
restore_window() {
  [ -n "$SAVED_SIZE" ] || return 0
  device shell wm size "$SAVED_SIZE" >/dev/null
  device shell wm density "$SAVED_DENSITY" >/dev/null
  SAVED_SIZE=""
}

restore_device() {
  [ -n "$IN_USE" ] || return 0
  restore_window
  device shell am broadcast -a com.android.systemui.demo -e command exit >/dev/null
  put_setting global sysui_demo_allowed "$SAVED_DEMO"
  device shell cmd uimode night "$SAVED_NIGHT" >/dev/null
  restore_fold
  # After the fold state, which can bring a rotation setting of its own.
  put_setting system user_rotation "$SAVED_ROTATION"
  put_setting system accelerometer_rotation "$SAVED_AUTO_ROTATION"
  IN_USE=""
}

cleanup() {
  # A second interrupt would leave the device half restored.
  trap '' INT TERM
  restore_device
  shutdown_started
}

demo() {
  device shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null
}

# A fixed clock, full battery and full signal, with no notification icon.
fix_status_bar() {
  device shell settings put global sysui_demo_allowed 1 &&
    demo enter &&
    demo clock -e hhmm 0900 &&
    demo battery -e level 100 -e plugged false &&
    demo network -e wifi show -e level 4 -e fully true &&
    demo network -e mobile show -e datatype none -e level 4 &&
    demo notifications -e visible false
}

use_device() {
  boot "$1" || return 1
  save_device
  # An install over a build signed with another key is refused.
  device uninstall "$APP_ID" >/dev/null 2>&1
  device uninstall "$APP_ID.test" >/dev/null 2>&1
  device install "$APK" && device install -t "$TEST_APK"
}

# check_image <file> <width> <height>
check_image() {
  local bytes size
  bytes="$(wc -c <"$1" | tr -d ' ')"
  [ "$bytes" -gt 0 ] || { echo "is empty"; return 1; }
  [ "$bytes" -lt "$MAX_BYTES" ] || { echo "is $bytes bytes, over 8 MB"; return 1; }
  size="$(sips -g pixelWidth -g pixelHeight "$1" | awk '/pixelWidth/ { w = $2 } /pixelHeight/ { h = $2 } END { print w "x" h }')"
  [ "$size" = "$2x$3" ] || { echo "is $size pixels, not $2x$3"; return 1; }
}

CAPTURED=()

# capture <set> <light or dark> <width> <height>
capture() {
  local store_set="$1" mode="$2" width="$3" height="$4" night=no log directory name file problem
  [ "$mode" = light ] || night=yes
  log="$LOG_DIR/$store_set-$mode.log"
  directory="$OUTPUT/$store_set/$mode"
  mkdir -p "$directory" || fail "set $store_set: cannot make $directory"
  # An image of an earlier run must not stand in for one that this run misses.
  for name in $(screens "$store_set" "$mode"); do
    rm -f "$directory/$name.jpg"
  done

  [[ "$(device shell pm clear "$APP_ID")" == *Success* ]] || fail "set $store_set: the app's data was not cleared"
  device shell cmd uimode night "$night" >/dev/null || fail "set $store_set: night mode was not set"
  wake
  device shell settings put system accelerometer_rotation 0 &&
    device shell settings put system user_rotation 0 &&
    fix_status_bar || fail "set $store_set: the rotation and the status bar were not set"

  echo "store-screenshots.sh: capturing $store_set, $mode"
  # storeCapture keeps the test runner from resetting the window size and density.
  device shell am instrument -w --no-window-animation \
    -e storeCapture true -e timeout_msec 300000 -e class "$APP_ID.StoreScreenshots" \
    "$APP_ID.test/$APP_ID.PrayerTestRunner" 2>&1 | tr -d '\r' | tee "$log"

  for name in $(screens "$store_set" "$mode"); do
    file="$directory/$name.jpg"
    device shell run-as "$APP_ID" ls "files/store-screenshots/$name.jpg" >/dev/null 2>&1 ||
      fail "set $store_set, screen $name ($mode): not captured, see $log"
    device exec-out run-as "$APP_ID" cat "files/store-screenshots/$name.jpg" >"$file" ||
      fail "set $store_set, screen $name ($mode): not copied from the device"
    # A phone's window shows Prayer Time in landscape.
    if [ "$name" = 06-prayer-time ] && { [ "$store_set" = phone ] || [ "$store_set" = foldable-outer ]; }; then
      problem="$(check_image "$file" "$height" "$width")" || fail "set $store_set, screen $name ($mode): $file $problem"
      CAPTURED+=("$file ${height}x$width")
    else
      problem="$(check_image "$file" "$width" "$height")" || fail "set $store_set, screen $name ($mode): $file $problem"
      CAPTURED+=("$file ${width}x$height")
    fi
  done
  grep -q '^OK (1 test)' "$log" || fail "set $store_set ($mode): the capture failed after its last screen, see $log"
}

command -v sips >/dev/null 2>&1 || fail "'sips' is not on the PATH, and the image sizes are read with it (macOS)"

# Every device is checked before the build, so a missing one cannot leave a half-captured listing.
AVDS="$("$EMULATOR" -list-avds)" || fail "cannot list virtual devices"
missing=0
for avd in pp_api36 pp_tablet_api36 pp_fold_api36; do
  if ! grep -qxF -- "$avd" <<<"$AVDS"; then
    echo "store-screenshots.sh: virtual device '$avd' does not exist, see android/scripts/create-avds.sh" >&2
    missing=1
  fi
done
[ "$missing" -eq 0 ] || exit 1

mkdir -p "$LOG_DIR" || fail "cannot make $LOG_DIR"
"$ANDROID_DIR/gradlew" -p "$ANDROID_DIR" :app:assembleDebug :app:assembleDebugAndroidTest ||
  fail "the build failed, so no set was captured"

trap cleanup EXIT
trap 'exit 130' INT TERM

current=""
for spec in "${SETS[@]}"; do
  read -r store_set avd fold width height density <<<"$spec"
  if [ "$avd" != "$current" ]; then
    restore_device
    shutdown_started
    use_device "$avd" || fail "set $store_set: $avd did not boot, or the app was not installed on it"
    current="$avd"
  fi
  if [ "$fold" != - ]; then
    restore_window
    hold "$fold" || fail "set $store_set: $avd did not reach its $fold state"
  fi
  set_window "$width" "$height" "$density" || fail "set $store_set: the window size and density were not set"
  capture "$store_set" light "$width" "$height"
  capture "$store_set" dark "$width" "$height"
  restore_window
done

echo "store-screenshots.sh: captured ${#CAPTURED[@]} images"
printf '%s\n' "${CAPTURED[@]}"
