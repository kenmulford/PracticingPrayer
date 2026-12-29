#!/usr/bin/env bash
# Upgrade-in-place gate for the native Android app.
# Builds 1.7.2 from tag v1.7.2 with the Android debug key, installs it on the pp_api36 emulator, seeds data and
# PIN 135790 through the Appium suite, then records the journal mode, files and alarms that 1.7.2 leaves behind.
# Then installs the native app over it and checks that the data, settings, PIN, reminders and launcher entry survive.
# Exit 0 only when every check passes. Needs Appium at APPIUM_SERVER_URL (default http://127.0.0.1:4723).
#   GATE_OLD_APP    a 1.7.2 APK to reuse; when the file is missing, the fresh build is copied there
#   GATE_LOG        the run log, and the findings go to its folder; unset, a new folder is made and kept
#   GATE_SEED_ONLY  1 stops after the findings
set -euo pipefail

APP_ID="com.multithreadedllc.prayercards"
MAIN_ACTIVITY="$APP_ID/crc6425c6d21f3599989c.MainActivity"
OLD_VERSION="1.7.2"
OLD_TAG="v1.7.2"
AVD="pp_api36"
APPIUM_URL="${APPIUM_SERVER_URL:-http://127.0.0.1:4723}"
KEYSTORE="$HOME/.android/debug.keystore"
SETTINGS_FILE="shared_prefs/${APP_ID}_preferences.xml"
PIN_FILE="shared_prefs/$APP_ID.microsoft.maui.essentials.preferences.xml"
PLUGIN_FILE="shared_prefs/plugin.LocalNotification.NotificationRepository.xml"
BOOT_SECONDS=300
LAUNCH_SECONDS=180
ALARM_SECONDS=180
# Polls in a row that must count the same alarms, because 1.7.2 schedules them one at a time.
ALARM_STEADY_POLLS=5
NATIVE_RECEIVER="$APP_ID/.reminders.ReminderAlarmReceiver"
NATIVE_ALARM_SECONDS=60
# Time for a launch to crash or to finish its rebuild.
SETTLE_SECONDS=5
TEST_CLASS="$APP_ID.UpgradeGateTests"
TEST_RUNNER="$APP_ID.test/androidx.test.runner.AndroidJUnitRunner"
# The seeded reminders, one of each kind.
REMINDER_COUNT=5
TABLES=(PrayerCard PrayerRequest PrayerTag CardBox)
# The names UpgradeGateTests reads the counts of TABLES by.
COUNT_ARGUMENTS=(cards prayers tags collections)
REMINDER_ROWS="select Id, PrayerFrequency, CanNotify, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsAnswered from PrayerRequest where CanNotify = 1 order by Id"
# What TestDataSeed.UpgradeGateSettings writes, as UpgradeGateChecks.swift (settingFailures) expects it: key, type, value.
SETTINGS=(
  "AutoModeIntervalSeconds int 45"
  "OverdueDayThreshold int 14"
  "DefaultNotifyHour int 7"
  "DefaultNotifyMinute int 30"
  "CollectionsBannerDismissed boolean true"
  "PrayerTimeLandscape boolean false"
  "ShareHandoffPrompted boolean true"
  "OnboardingComplete boolean true"
  "OnboardingStep string Complete"
)

# This Mac's SDK and JDK. A value already set wins.
if [ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Library/Developer/Android/sdk" ]; then
  export ANDROID_HOME="$HOME/Library/Developer/Android/sdk"
fi
if [ -z "${JAVA_HOME:-}" ] && [ -d "$HOME/Library/Developer/Android/jdk" ]; then
  export JAVA_HOME="$HOME/Library/Developer/Android/jdk"
fi
# global.json pins an SDK that a newer dotnet on PATH refuses, so a per-user install wins.
if [ -x "$HOME/.dotnet/dotnet" ]; then
  export DOTNET_ROOT="$HOME/.dotnet"
  export PATH="$DOTNET_ROOT:$PATH"
fi

STEP_NUMBER=0
STEP_NAME=""
step() { STEP_NUMBER=$((STEP_NUMBER + 1)); STEP_NAME="$1"; printf '\n%s step %s: %s\n' "$(date +%T)" "$STEP_NUMBER" "$1"; }
fail() { printf '\nupgrade-gate: %s\n' "$1" >&2; exit 1; }

# A failed check is kept and the run goes on, so that one run names every failed check.
FAILURES=()
check_failed() { FAILURES+=("$1"); printf 'upgrade-gate: FAILED %s\n' "$1"; }
# expect <check> <expected> <actual>
expect() { [ "$2" = "$3" ] || check_failed "$1: expected $2, actual $3"; }
report_failures() {
  [ "${#FAILURES[@]}" -gt 0 ] || return 0
  printf '\nupgrade-gate: FAIL, %s failed check(s)\n' "${#FAILURES[@]}"
  printf '  %s\n' "${FAILURES[@]}"
  # The list names each check, so the step the run happens to end in is not the failed one.
  STEP_NAME=""
  exit 1
}

[ -n "${ANDROID_HOME:-}" ] || fail "ANDROID_HOME is not set and no SDK is at $HOME/Library/Developer/Android/sdk"
ADB="$ANDROID_HOME/platform-tools/adb"
EMULATOR="$ANDROID_HOME/emulator/emulator"
# The seed test calls adb by name.
export PATH="$ANDROID_HOME/platform-tools:$PATH"

ROOT="$(git rev-parse --show-toplevel)"
if [ -n "${GATE_LOG:-}" ]; then
  GATE_DIR="$(dirname "$GATE_LOG")"
  mkdir -p "$GATE_DIR"
else
  GATE_DIR="$(mktemp -d "${TMPDIR:-/tmp}/upgrade-gate.XXXXXX")"
  GATE_LOG="$GATE_DIR/gate.log"
fi
# Resolved because the MAUI resizetizer fails when the project path goes through the /var symlink.
TMP="$(realpath "$(mktemp -d)")"
WORKTREE="$TMP/pp-$OLD_VERSION"
SERIAL=""
EMULATOR_PID=""

: >"$GATE_LOG"
exec > >(tee -a "$GATE_LOG") 2>&1
echo "log and findings: $GATE_DIR"

shutdown_emulator() {
  if kill -0 "$EMULATOR_PID" 2>/dev/null; then
    if [ -n "$SERIAL" ]; then
      "$ADB" -s "$SERIAL" emu kill >/dev/null 2>&1 || true
    fi
    local waited=0
    while kill -0 "$EMULATOR_PID" 2>/dev/null && [ "$waited" -lt 60 ]; do
      sleep 1
      waited=$((waited + 1))
    done
    kill "$EMULATOR_PID" 2>/dev/null || true
  fi
  wait "$EMULATOR_PID" 2>/dev/null || true
}

cleanup() {
  local code=$?
  if [ "$code" != 0 ] && [ -n "$STEP_NAME" ]; then
    printf 'upgrade-gate: FAIL at step %s: %s\n' "$STEP_NUMBER" "$STEP_NAME"
  fi
  if [ -n "$EMULATOR_PID" ]; then
    shutdown_emulator
  fi
  if [ -d "$WORKTREE" ]; then
    git -C "$ROOT" worktree remove --force "$WORKTREE" || echo "upgrade-gate: could not remove the worktree $WORKTREE"
  fi
  rm -rf "$TMP"
  echo "log and findings: $GATE_DIR"
  exit "$code"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

# wait_for <what> <seconds> <command...> runs the command every 2 s until it succeeds.
wait_for() {
  local what="$1" seconds="$2" deadline
  deadline=$((SECONDS + seconds))
  shift 2
  until "$@"; do
    [ "$SECONDS" -lt "$deadline" ] || fail "timed out after ${seconds}s waiting for $what"
    sleep 2
  done
}

device_serials() {
  "$ADB" devices | awk 'listed && NF { print $1 } /^List of devices/ { listed = 1 }'
}

avd_name() {
  case "$1" in
    emulator-*) "$ADB" -s "$1" emu avd name 2>/dev/null | tr -d '\r' | head -n 1 || true ;;
  esac
}

find_emulator() {
  local serial
  for serial in $(device_serials); do
    if [ "$(avd_name "$serial")" = "$AVD" ]; then
      echo "$serial"
      return 0
    fi
  done
}

booted() {
  if [ -n "$EMULATOR_PID" ] && ! kill -0 "$EMULATOR_PID" 2>/dev/null; then
    fail "the $AVD emulator exited while booting (log: $GATE_DIR/emulator.log)"
  fi
  [ -n "$SERIAL" ] || SERIAL="$(find_emulator)"
  [ -n "$SERIAL" ] && [ "$("$ADB" -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]
}

run_as() {
  "$ADB" shell run-as "$APP_ID" "$@"
}

has_file() {
  run_as ls "$1" >/dev/null 2>&1
}

# exec-out keeps binary files intact but hides a failed cat, so a caller checks has_file first.
pull_file() {
  "$ADB" exec-out run-as "$APP_ID" cat "$1" >"$2"
}

pull_database() {
  local name
  mkdir -p "$1"
  has_file files/prayer_app.db || fail "files/prayer_app.db is missing"
  for name in prayer_app.db prayer_app.db-wal prayer_app.db-shm; do
    if has_file "files/$name"; then
      pull_file "files/$name" "$1/$name"
    fi
  done
}

# query_database <folder> <sql> [sqlite3 option] queries a second copy, because closing a WAL database deletes
# its sidecar files.
query_database() {
  local copy
  copy="$(mktemp -d "$TMP/query.XXXXXX")"
  cp "$1"/prayer_app.db* "$copy/"
  sqlite3 "${3:--noheader}" "$copy/prayer_app.db" "$2"
}

launch() {
  "$ADB" shell am start -W -n "$MAIN_ACTIVITY" >/dev/null || fail "cannot start $OLD_VERSION"
}

# 1.7.2 Debug clears FirstRun as the last thing its startup does.
first_launch_done() {
  local settings
  settings="$(run_as cat "$SETTINGS_FILE" 2>/dev/null)" || return 1
  grep -qF 'name="FirstRun" value="false"' <<<"$settings"
}

# The app's pending alarms, each as its header line and the lines indented under it.
app_alarms() {
  "$ADB" shell dumpsys alarm | tr -d '\r' | awk -v app="$APP_ID" '
    { indent = match($0, /[^ ]/) - 1 }
    inside && indent > base { print; next }
    { inside = 0 }
    /^ *(RTC|RTC_WAKEUP|ELAPSED|ELAPSED_WAKEUP) #[0-9]+: Alarm\{/ && index($0, " " app "}") {
      inside = 1
      base = indent
      print
    }
  '
}

ALARM_COUNT=0
STEADY_POLLS=0
alarms_settled() {
  local count
  app_alarms >"$TMP/alarms.txt"
  count="$(grep -c ': Alarm{' "$TMP/alarms.txt" || true)"
  if [ "$count" -gt 0 ] && [ "$count" = "$ALARM_COUNT" ]; then
    STEADY_POLLS=$((STEADY_POLLS + 1))
  else
    STEADY_POLLS=0
  fi
  ALARM_COUNT="$count"
  [ "$STEADY_POLLS" -ge "$ALARM_STEADY_POLLS" ]
}

# alarm_list <app_alarms output> prints "trigger-time receiver" for each alarm.
alarm_list() {
  awk '
    /: Alarm\{/ { fire_at = ""; if (match($0, /origWhen [0-9]+/)) fire_at = substr($0, RSTART + 9, RLENGTH - 9) }
    /^ *tag=\*[a-z]*alarm\*:/ { sub(/^ *tag=\*[a-z]*alarm\*:/, ""); print fire_at, $0 }
  ' "$1"
}

native_alarms() {
  alarm_list "$1" | awk -v receiver="$NATIVE_RECEIVER" '$2 == receiver'
}

native_alarm_count() {
  native_alarms "$1" | grep -c . || true
}

# Takes the dump and the device time it was taken at, and succeeds once the native alarms are all there.
DUMP_TIME=""
native_alarms_pending() {
  DUMP_TIME="$("$ADB" shell date +%s | tr -d '\r')000"
  app_alarms >"$GATE_DIR/alarms-after-install.txt"
  [ "$(native_alarm_count "$GATE_DIR/alarms-after-install.txt")" = "$REMINDER_COUNT" ]
}

# setting_line <settings file> <key>
setting_line() {
  grep -F "name=\"$2\"" "$1" | sed 's/^ *//' || true
}

# check_settings <settings file> <when> compares the nine elements, so that a changed type fails too.
check_settings() {
  local setting key type value entry actual
  for setting in "${SETTINGS[@]}"; do
    read -r key type value <<<"$setting"
    if [ "$type" = string ]; then
      entry="<string name=\"$key\">$value</string>"
    else
      entry="<$type name=\"$key\" value=\"$value\" />"
    fi
    actual="$(setting_line "$1" "$key")"
    expect "setting $key $2" "$entry" "${actual:-none}"
  done
}

table_count() {
  query_database "$1" "select count(*) from $2"
}

# The report's stack trace starts with the failed assertion's message, which holds each failed check of the test.
failure_message() {
  awk '
    /^INSTRUMENTATION_RESULT: shortMsg=/ { sub(/^[^=]*=/, ""); print }
    /^INSTRUMENTATION_STATUS: stack=/ && !seen { sub(/^[^=]*=/, ""); inside = seen = 1 }
    inside && /^[[:space:]]+at / { inside = 0 }
    inside
  ' "$1"
}

step "check the debug key, Appium and the devices"
[ -f "$KEYSTORE" ] || fail "the Android debug keystore is missing at $KEYSTORE"
curl -fsS "$APPIUM_URL/status" >/dev/null || fail "Appium does not answer at $APPIUM_URL (start: appium --port 4723)"
[ -x "$ADB" ] || fail "adb not found at $ADB"
SERIALS="$(device_serials)" || fail "adb devices failed"
for serial in $SERIALS; do
  name="$(avd_name "$serial")"
  [ "$name" = "$AVD" ] \
    || fail "adb lists $serial (${name:-not an emulator}); disconnect every device but the $AVD emulator, because this script uninstalls the app"
done

if [ -n "${GATE_OLD_APP:-}" ] && [ -f "$GATE_OLD_APP" ]; then
  step "reuse the built $OLD_VERSION APK"
  OLD_APK="$GATE_OLD_APP"
else
  step "build $OLD_VERSION from $OLD_TAG"
  git -C "$ROOT" worktree add --detach "$WORKTREE" "$OLD_TAG" >/dev/null || fail "cannot create a worktree of $OLD_TAG"
  BUILD_LOG="$GATE_DIR/build-$OLD_VERSION.log"
  # Run inside the worktree, so dotnet reads the tag's global.json. The signing properties replace the release
  # keystore of PrayerApp.csproj, and the embedded assemblies let a plain adb install launch.
  (cd "$WORKTREE" && dotnet build PrayerApp/PrayerApp.csproj -f net10.0-android -c Debug \
    -p:EmbedAssembliesIntoApk=true \
    -p:AndroidKeyStore=true \
    -p:AndroidSigningKeyStore="$KEYSTORE" \
    -p:AndroidSigningKeyAlias=androiddebugkey \
    -p:AndroidSigningStorePass=android \
    -p:AndroidSigningKeyPass=android \
    -p:AndroidSdkDirectory="$ANDROID_HOME" \
    ${JAVA_HOME:+"-p:JavaSdkDirectory=$JAVA_HOME"}) >"$BUILD_LOG" 2>&1 \
    || { tail -n 30 "$BUILD_LOG" | cut -c1-300; fail "the $OLD_VERSION build failed (log: $BUILD_LOG)"; }
  OLD_APK="$WORKTREE/PrayerApp/bin/Debug/net10.0-android/$APP_ID-Signed.apk"
  [ -f "$OLD_APK" ] || fail "the $OLD_VERSION APK is not at $OLD_APK"
  if [ -n "${GATE_OLD_APP:-}" ]; then
    mkdir -p "$(dirname "$GATE_OLD_APP")"
    cp "$OLD_APK" "$GATE_OLD_APP"
  fi
fi

step "check the version name"
AAPT2="$(ls "$ANDROID_HOME"/build-tools/*/aapt2 | sort -V | tail -n 1)" || fail "aapt2 not found under $ANDROID_HOME/build-tools"
BADGING="$("$AAPT2" dump badging "$OLD_APK")" || fail "cannot read $OLD_APK"
APK_VERSION="$(sed -n "s/^package: .*versionName='\([^']*\)'.*/\1/p" <<<"$BADGING")"
[ "$APK_VERSION" = "$OLD_VERSION" ] || fail "the APK at $OLD_APK is version '${APK_VERSION:-unreadable}', expected $OLD_VERSION"

step "emulator"
SERIAL="$(find_emulator)"
if [ -z "$SERIAL" ]; then
  # No snapshot, because one saved while a "System UI isn't responding" dialog is up restores it on every start.
  "$EMULATOR" -avd "$AVD" -no-snapshot >"$GATE_DIR/emulator.log" 2>&1 &
  EMULATOR_PID=$!
fi
wait_for "the $AVD emulator to boot" "$BOOT_SECONDS" booted
export ANDROID_SERIAL="$SERIAL"

step "install $OLD_VERSION"
"$ADB" uninstall "$APP_ID" >/dev/null 2>&1 || true
"$ADB" install "$OLD_APK" || fail "cannot install $OLD_APK"

step "first launch, so $OLD_VERSION creates its own database"
launch
wait_for "$OLD_VERSION to finish its first launch" "$LAUNCH_SECONDS" first_launch_done
"$ADB" shell am force-stop "$APP_ID"

step "record the journal mode of that database"
pull_database "$GATE_DIR/first-launch-db"
FIRST_MODE="$(query_database "$GATE_DIR/first-launch-db" 'pragma journal_mode')"
echo "journal mode: $FIRST_MODE"

step "seed data, settings, PIN and notification permission"
(cd "$ROOT" && UPGRADE_GATE=1 UITEST_PLATFORM=android ANDROID_AVD="$AVD" APPIUM_SERVER_URL="$APPIUM_URL" \
  dotnet test PrayerApp.UITests/PrayerApp.UITests.csproj --filter "FullyQualifiedName~UpgradeGateSeedTests") \
  || fail "the seed test UpgradeGateSeedTests failed"

step "check the notification permission and the PIN"
PACKAGE="$("$ADB" shell dumpsys package "$APP_ID")"
grep -qF 'android.permission.POST_NOTIFICATIONS: granted=true' <<<"$PACKAGE" || fail "POST_NOTIFICATIONS is not granted"
has_file "$PIN_FILE" || fail "the PIN preferences file $PIN_FILE is missing"

# A force stop drops the app's alarms, and 1.7.2 schedules them from the database only as its process starts.
step "cold start, so $OLD_VERSION schedules its alarms"
"$ADB" shell am force-stop "$APP_ID"
launch
wait_for "alarms of the app in dumpsys alarm" "$ALARM_SECONDS" alarms_settled
# Home, not a force stop, which would drop the alarms and keep the app from receiving broadcasts.
"$ADB" shell input keyevent KEYCODE_HOME

step "record what $OLD_VERSION leaves behind"
cp "$TMP/alarms.txt" "$GATE_DIR/alarms.txt"
pull_database "$GATE_DIR/seeded-db"
has_file "$SETTINGS_FILE" || fail "the settings file $SETTINGS_FILE is missing"
pull_file "$SETTINGS_FILE" "$GATE_DIR/settings.xml"
has_file "$PLUGIN_FILE" || fail "the notification plugin's preferences file $PLUGIN_FILE is missing"
pull_file "$PLUGIN_FILE" "$GATE_DIR/plugin-preferences.xml"
run_as find files shared_prefs -type f | tr -d '\r' | sort >"$GATE_DIR/files.txt"
SEEDED_MODE="$(query_database "$GATE_DIR/seeded-db" 'pragma journal_mode')"
query_database "$GATE_DIR/seeded-db" \
  "select Id, Title, PrayerFrequency, CanNotify, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate from PrayerRequest where Title like '% UpgradeGate' order by Id" \
  -header >"$GATE_DIR/reminders.txt"
REMINDERS="$(query_database "$GATE_DIR/seeded-db" "select count(*) from PrayerRequest where Title like '% UpgradeGate'")"
[ "$REMINDERS" = 5 ] || fail "the database holds $REMINDERS of the five UpgradeGate reminder prayers"

check_settings "$GATE_DIR/settings.xml" "after the seed"
report_failures

{
  echo "journal mode after the first launch: $FIRST_MODE"
  echo "journal mode after the seed: $SEEDED_MODE"
  echo "database files after the first launch:"
  ls "$GATE_DIR/first-launch-db"
  echo "files/ and shared_prefs/:"
  cat "$GATE_DIR/files.txt"
  echo "pending alarms: $ALARM_COUNT, each with its receiver (tag) and trigger time (origWhen):"
  grep -E '^ *(tag=|type=)' "$GATE_DIR/alarms.txt" || true
  echo "seeded reminders:"
  cat "$GATE_DIR/reminders.txt"
} | tee "$GATE_DIR/findings.txt"

if [ "${GATE_SEED_ONLY:-}" = 1 ]; then
  printf '\nupgrade-gate: PASS (seed only)\n'
  exit 0
fi

step "check the row counts and the reminder rows before the native install"
COUNTS=()
for table in "${TABLES[@]}"; do
  count="$(table_count "$GATE_DIR/seeded-db" "$table")"
  echo "$table: $count"
  [ "$count" -gt 0 ] || check_failed "row count of $table before the install: expected more than 0, actual $count"
  COUNTS+=("$count")
done
query_database "$GATE_DIR/seeded-db" "$REMINDER_ROWS" >"$GATE_DIR/reminder-rows.txt"
cat "$GATE_DIR/reminder-rows.txt"
expect "reminder rows before the install" "$REMINDER_COUNT" "$(grep -c . "$GATE_DIR/reminder-rows.txt" || true)"
report_failures

step "build the native app and its instrumented test"
BUILD_LOG="$GATE_DIR/build-native.log"
"$ROOT/android/gradlew" -p "$ROOT/android" :app:assembleDebug :app:assembleDebugAndroidTest >"$BUILD_LOG" 2>&1 \
  || { tail -n 30 "$BUILD_LOG" | cut -c1-300; fail "the native build failed (log: $BUILD_LOG)"; }
NATIVE_APK="$ROOT/android/app/build/outputs/apk/debug/app-debug.apk"
TEST_APK="$ROOT/android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
[ -f "$NATIVE_APK" ] || fail "the native APK is not at $NATIVE_APK"
[ -f "$TEST_APK" ] || fail "the test APK is not at $TEST_APK"

# From here the app is never uninstalled, and nothing force-stops it until both alarm dumps are taken, because a
# stopped app's alarms are cancelled.
step "install the native app over $OLD_VERSION"
"$ADB" install -r "$NATIVE_APK" || fail "adb install -r refused $NATIVE_APK"
INSTALLED_AT=$SECONDS

step "wait for the alarms that MY_PACKAGE_REPLACED sets, before anything starts the app"
until native_alarms_pending; do
  [ "$SECONDS" -lt $((INSTALLED_AT + NATIVE_ALARM_SECONDS)) ] || break
  sleep 2
done
ALARM_TIMES="$(native_alarms "$GATE_DIR/alarms-after-install.txt" | awk '{ print $1 }' | sort | paste -sd, -)"
ACTUAL_ALARMS="$(alarm_list "$GATE_DIR/alarms-after-install.txt")"
echo "$ACTUAL_ALARMS"
[ "$(native_alarm_count "$GATE_DIR/alarms-after-install.txt")" = "$REMINDER_COUNT" ] \
  || check_failed "alarm check: expected $REMINDER_COUNT alarms to \
$NATIVE_RECEIVER within ${NATIVE_ALARM_SECONDS}s of the install, one for each of the reminder prayers \
$(cut -d '|' -f 1 "$GATE_DIR/reminder-rows.txt" | paste -sd, -), actual: ${ACTUAL_ALARMS:-none}"

step "first launch through $MAIN_ACTIVITY"
STARTED="$("$ADB" shell am start -W -n "$MAIN_ACTIVITY" 2>&1)" || fail "the first launch failed: $STARTED"
echo "$STARTED"
grep -q '^Status: ok' <<<"$STARTED" || fail "the first launch did not report Status: ok"
sleep "$SETTLE_SECONDS"
"$ADB" shell pidof "$APP_ID" >/dev/null || fail "the app's process stopped after the first launch"

step "check the alarms, the data and the settings after the first launch"
app_alarms >"$GATE_DIR/alarms-after-launch.txt"
# The brief's "The upgrade contract" lists no 1.7.2 alarm that cannot be cancelled, so none is allowed.
{ alarm_list "$GATE_DIR/alarms.txt"; alarm_list "$ROOT/contracts/android-upgrade/alarms.txt"; } \
  | awk '{ print $2 }' | sort -u >"$TMP/legacy-receivers.txt"
LEFT="$(alarm_list "$GATE_DIR/alarms-after-launch.txt" | grep -F -f "$TMP/legacy-receivers.txt" || true)"
[ -z "$LEFT" ] || check_failed "1.7.2 alarms after the first launch: expected none, actual: $LEFT"

pull_database "$GATE_DIR/launched-db"
for i in "${!TABLES[@]}"; do
  expect "row count of ${TABLES[$i]} after the first launch" \
    "${COUNTS[$i]}" "$(table_count "$GATE_DIR/launched-db" "${TABLES[$i]}")"
done
expect "reminder rows after the first launch" \
  "$(cat "$GATE_DIR/reminder-rows.txt")" "$(query_database "$GATE_DIR/launched-db" "$REMINDER_ROWS")"
has_file "$SETTINGS_FILE" || fail "the settings file $SETTINGS_FILE is missing"
pull_file "$SETTINGS_FILE" "$GATE_DIR/settings-after.xml"
check_settings "$GATE_DIR/settings-after.xml" "after the first launch"

step "run $TEST_CLASS"
"$ADB" install -r -t "$TEST_APK" || fail "adb install -r refused $TEST_APK"
# adb drops an empty argument, so a missing alarm list is passed as a word.
TEST_ARGUMENTS=(-e upgradeGate true -e class "$TEST_CLASS" -e dumpTime "$DUMP_TIME" -e alarmTimes "${ALARM_TIMES:-none}")
for i in "${!TABLES[@]}"; do
  TEST_ARGUMENTS+=(-e "${COUNT_ARGUMENTS[$i]}" "${COUNTS[$i]}")
done
for setting in "${SETTINGS[@]}"; do
  read -r key type value <<<"$setting"
  TEST_ARGUMENTS+=(-e "$key" "$value")
done
REPORT="$GATE_DIR/instrumentation.txt"
"$ADB" shell am instrument -w -r "${TEST_ARGUMENTS[@]}" "$TEST_RUNNER" 2>&1 | tr -d '\r' >"$REPORT" \
  || check_failed "am instrument: expected exit 0, actual a failure"
cat "$REPORT"
# A crash, a failure, a skip and a run of no test all leave am with exit 0, so the report decides.
if ! grep -qx 'INSTRUMENTATION_CODE: -1' "$REPORT" \
  || ! grep -qx 'INSTRUMENTATION_STATUS_CODE: 0' "$REPORT" \
  || grep -q -e '^INSTRUMENTATION_STATUS_CODE: -' -e '^INSTRUMENTATION_RESULT: shortMsg=' "$REPORT"; then
  MESSAGE="$(failure_message "$REPORT")"
  check_failed "$TEST_CLASS: expected it to run and pass, actual: ${MESSAGE:-it did not, see $REPORT}"
fi

report_failures
printf '\nupgrade-gate: PASS\n'
