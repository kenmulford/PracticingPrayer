#!/usr/bin/env bash
# Creates the tablet and the foldable virtual devices of the UI tests where they are missing. A device that
# exists is left as it is, and nothing is deleted.
set -uo pipefail

SELF="${BASH_SOURCE[0]}"
case "$SELF" in
  */*) DIR="${SELF%/*}" ;;
  *) DIR="." ;;
esac
. "$DIR/common.sh"

TABLET_PROFILE="pixel_tablet"
# The profile with closed, half opened and opened states whose unfolded size is nearest 840 by 900 dp, among
# those for API 36. pixel_10_pro_fold has the same screen and needs API 36.1.
FOLD_PROFILE="pixel_9_pro_fold"

fail() {
  echo "create-avds.sh: $1" >&2
  exit 1
}

command -v android >/dev/null 2>&1 || fail "the 'android' command line tool is not on the PATH"
# The UI tests take their emulator from ANDROID_HOME, which 'android info sdk' ignores.
SDK="${ANDROID_HOME:-$(android info sdk)}" && [ -d "$SDK" ] || fail "no Android SDK folder at '$SDK' (ANDROID_HOME, or else 'android info sdk')"
AVDMANAGER="$SDK/cmdline-tools/latest/bin/avdmanager"
[ -x "$AVDMANAGER" ] || fail "avdmanager is missing at $AVDMANAGER (SDK package cmdline-tools/latest)"
[ -x "$SDK/emulator/emulator" ] || fail "the emulator is missing at $SDK/emulator/emulator (SDK package emulator)"

case "$(uname -m)" in
  arm64 | aarch64) ABI="arm64-v8a" ;;
  x86_64 | amd64) ABI="x86_64" ;;
  *) fail "there is no system image for the processor '$(uname -m)'" ;;
esac
IMAGE="system-images/android-36/google_apis/$ABI"

AVDS="$("$SDK/emulator/emulator" -list-avds)" || fail "the emulator cannot list the virtual devices"
missing=()
for device in "pp_tablet_api36:$TABLET_PROFILE" "pp_fold_api36:$FOLD_PROFILE"; do
  grep -qxF -- "${device%%:*}" <<<"$AVDS" || missing+=("$device")
done
if [ "${#missing[@]}" -eq 0 ]; then
  echo "create-avds.sh: both virtual devices exist"
  exit 0
fi

# Every profile is checked before the first device is made.
PROFILES="$("$AVDMANAGER" list device -c)" || fail "avdmanager cannot list the device profiles"
for device in "${missing[@]}"; do
  grep -qxF -- "${device#*:}" <<<"$PROFILES" || fail "the device profile '${device#*:}' is not installed"
done

if [ ! -f "$SDK/$IMAGE/package.xml" ]; then
  android --sdk="$SDK" sdk install "$IMAGE" && [ -f "$SDK/$IMAGE/package.xml" ] || fail "the system image '$IMAGE' cannot be installed"
fi

for device in "${missing[@]}"; do
  name="${device%%:*}"
  # Never with -f, which overwrites a device.
  "$AVDMANAGER" create avd -n "$name" -k "${IMAGE//\//;}" -d "${device#*:}" || fail "avdmanager cannot create '$name'"
  echo "create-avds.sh: created $name"
done
