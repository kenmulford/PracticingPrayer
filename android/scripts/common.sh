# Sourced by the scripts of this folder, for the Android tools of this machine and the emulator they work on.

# This Mac's SDK and JDK. A value already set, as on a CI runner, wins.
if [ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Library/Developer/Android/sdk" ]; then
  export ANDROID_HOME="$HOME/Library/Developer/Android/sdk"
fi
if [ -z "${JAVA_HOME:-}" ] && [ -d "$HOME/Library/Developer/Android/jdk" ]; then
  export JAVA_HOME="$HOME/Library/Developer/Android/jdk"
fi
ADB="${ANDROID_HOME:+$ANDROID_HOME/platform-tools/}adb"
EMULATOR="${ANDROID_HOME:+$ANDROID_HOME/emulator/}emulator"

# The serial of the emulator in use, and the process of the one start_emulator started.
SERIAL=""
STARTED_PID=""

# Prints nothing for a device that is not an emulator.
avd_name() {
  case "$1" in
    emulator-*) "$ADB" -s "$1" emu avd name 2>/dev/null | tr -d '\r' | head -n 1 || true ;;
  esac
}

# Prints the serial of the running emulator of a virtual device, or nothing. Only emulator-NNNN serials are read,
# so a physical device is never addressed.
serial_of() {
  local serial
  for serial in $("$ADB" devices | awk '$1 ~ /^emulator-[0-9]+$/ { print $1 }'); do
    if [ "$(avd_name "$serial")" = "$1" ]; then
      echo "$serial"
      return 0
    fi
  done
}

booted() {
  [ "$("$ADB" -s "$1" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]
}

# start_emulator <virtual device> <log>
start_emulator() {
  # No snapshot, because one saved while a "System UI isn't responding" dialog is up restores it on every start.
  "$EMULATOR" -avd "$1" -no-snapshot >"$2" 2>&1 &
  STARTED_PID=$!
}

# Shuts down the emulator that start_emulator started, and no other.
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
    kill "$STARTED_PID" 2>/dev/null || true
  fi
  wait "$STARTED_PID" 2>/dev/null || true
  STARTED_PID=""
}
