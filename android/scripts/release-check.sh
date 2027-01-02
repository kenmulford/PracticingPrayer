#!/usr/bin/env bash
# Checks a release bundle before it is uploaded to Play. Every check runs, and the exit is 0 only when all pass.
#
#   bash android/scripts/release-check.sh <bundle.aab> <highest version code on Play>
#
# Needs git, objdump, bundletool with its Java, unzip, awk, grep, head, mktemp, rm, sed, sort and tr.
# bundletool runs as `java -jar "$BUNDLETOOL_JAR"` when that variable is set, and as `bundletool` from PATH
# otherwise.
set -uo pipefail

VERSION_OFFSET=2000000
REMOVED_PERMISSIONS="INTERNET ACCESS_NETWORK_STATE WAKE_LOCK VIBRATE USE_FINGERPRINT"
# objdump writes an alignment as a power of two, and 2**14 is 16 KB.
LEAST_ALIGNMENT=14

SELF="${BASH_SOURCE[0]}"
case "$SELF" in
  */*) DIR="${SELF%/*}" ;;
  *) DIR="." ;;
esac
ANDROID_DIR="$(cd "$DIR/.." && pwd)"
GRADLE_FILE="$ANDROID_DIR/app/build.gradle.kts"

die() { printf 'release-check: %s\n' "$1" >&2; exit 1; }

FAILED=0
pass() { printf 'PASS: %s\n' "$1"; }
failed() { printf 'FAIL: %s\n' "$1"; FAILED=1; }

[ "$#" -eq 2 ] \
  || die "expected 2 arguments, got $#. Usage: release-check.sh <bundle.aab> <highest version code on Play>"
BUNDLE="$1"
PLAY_CODE="$2"

case "$PLAY_CODE" in
  '' | *[!0-9]*) die "the highest version code on Play must be a whole number, got '$PLAY_CODE'" ;;
esac
# A longer number would overflow the shell's arithmetic and could compare as negative.
[ "${#PLAY_CODE}" -le 10 ] || die "the highest version code on Play must be a whole number of at most 10 digits, got '$PLAY_CODE'"
PLAY_CODE=$((10#$PLAY_CODE))

[ -f "$BUNDLE" ] && [ -r "$BUNDLE" ] || die "not a readable app bundle: '$BUNDLE' is not a readable file"
case "$BUNDLE" in
  -*) BUNDLE="./$BUNDLE" ;;
esac
command -v unzip >/dev/null 2>&1 || die "unzip is not on PATH"
TMP="$(mktemp -d "${TMPDIR:-/tmp}/release-check.XXXXXX")" || die "mktemp could not make a temporary folder"
trap 'rm -rf "$TMP"' EXIT
trap 'exit 130' INT TERM

ENTRIES="$(unzip -Z1 "$BUNDLE" 2>&1)" \
  || die "not a readable app bundle: unzip failed on '$BUNDLE': $(head -n 3 <<<"$ENTRIES" | tr '\n' ' ')"
grep -qx 'BundleConfig\.pb' <<<"$ENTRIES" && grep -qx 'base/manifest/AndroidManifest\.xml' <<<"$ENTRIES" \
  || die "not a readable app bundle: '$BUNDLE' has no BundleConfig.pb or no base/manifest/AndroidManifest.xml"

if [ -n "${BUNDLETOOL_JAR:-}" ]; then
  BUNDLETOOL=(java -jar "$BUNDLETOOL_JAR")
else
  BUNDLETOOL=(bundletool)
fi

# dump <manifest|config> sets OUT to what bundletool prints, or WHY to the reason it could not.
dump() {
  OUT=""
  if ! command -v "${BUNDLETOOL[0]}" >/dev/null 2>&1; then
    WHY="bundletool cannot run because ${BUNDLETOOL[0]} is not on PATH"
    return 1
  fi
  if ! OUT="$("${BUNDLETOOL[@]}" dump "$1" "--bundle=$BUNDLE" 2>"$TMP/bundletool.log")"; then
    WHY="bundletool dump $1 failed: $(head -n 3 "$TMP/bundletool.log" | tr '\n' ' ')"
    return 1
  fi
}

# Sets COUNT to the commit count of this repository, or WHY to the reason it cannot be trusted.
commit_count() {
  if ! command -v git >/dev/null 2>&1; then
    WHY="git is not on PATH"
    return 1
  fi
  local shallow
  if ! shallow="$(git -C "$ANDROID_DIR" rev-parse --is-shallow-repository 2>"$TMP/git.log")"; then
    WHY="git failed: $(head -n 1 "$TMP/git.log")"
    return 1
  fi
  if [ "$shallow" != false ]; then
    WHY="this is a shallow clone, so the commit count is partial. Run 'git fetch --unshallow'"
    return 1
  fi
  if ! COUNT="$(git -C "$ANDROID_DIR" rev-list --count HEAD 2>"$TMP/git.log")"; then
    WHY="git failed: $(head -n 1 "$TMP/git.log")"
    return 1
  fi
}

# attribute <name>, reading one element per line, prints the value each line gives that attribute.
attribute() { sed -n "s/.* android:$1=\"\([^\"]*\)\".*/\1/p"; }

ELEMENTS=""
MANIFEST=""
MANIFEST_WHY=""
if dump manifest; then
  # One element per line, however bundletool wraps them.
  ELEMENTS="$(printf '%s' "$OUT" | tr '\n' ' ' | tr '<' '\n')"
  MANIFEST="$(grep '^manifest ' <<<"$ELEMENTS")"
  [ -n "$MANIFEST" ] && grep -q '^/manifest>' <<<"$ELEMENTS" \
    || MANIFEST_WHY="bundletool dump manifest printed no whole manifest"
else
  MANIFEST_WHY="$WHY"
fi

CODE=""
NAME=""
if [ -z "$MANIFEST_WHY" ]; then
  CODE="$(attribute versionCode <<<"$MANIFEST")"
  NAME="$(attribute versionName <<<"$MANIFEST")"
fi
case "$CODE" in
  '' | *[!0-9]*) CODE="" ;;
esac
CODE_WHY="${MANIFEST_WHY:-the manifest has no numeric versionCode}"

if [ -z "$CODE" ]; then
  failed "version code against the commit count: $CODE_WHY"
elif ! commit_count; then
  failed "version code $CODE not compared with the commit count: $WHY"
elif [ "$CODE" = "$((VERSION_OFFSET + COUNT))" ]; then
  pass "version code $CODE equals $VERSION_OFFSET + $COUNT commits"
else
  failed "version code $CODE differs from $((VERSION_OFFSET + COUNT)), which is $VERSION_OFFSET + $COUNT commits"
fi

if [ -z "$CODE" ]; then
  failed "version code against Play: $CODE_WHY"
elif [ "$CODE" -gt "$PLAY_CODE" ]; then
  pass "version code $CODE is above $PLAY_CODE, the highest on Play"
else
  failed "version code $CODE is not above $PLAY_CODE, the highest on Play"
fi

WANTED="$(sed -n 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"\([^"]*\)".*/\1/p' "$GRADLE_FILE")"
case "$WANTED" in
  '' | *$'\n'*) failed "version name: cannot read one versionName from $GRADLE_FILE" ;;
  *)
    if [ -z "$NAME" ]; then
      failed "version name against '$WANTED': ${MANIFEST_WHY:-the manifest has no versionName}"
    elif [ "$NAME" = "$WANTED" ]; then
      pass "version name $NAME equals $WANTED in android/app/build.gradle.kts"
    else
      failed "version name $NAME differs from $WANTED in android/app/build.gradle.kts"
    fi
    ;;
esac

PERMISSIONS=""
NAMES=""
PERMISSIONS_WHY="$MANIFEST_WHY"
if [ -z "$PERMISSIONS_WHY" ]; then
  PERMISSIONS="$(grep -E '^uses-permission(-sdk-23)?[ />]' <<<"$ELEMENTS")"
  NAMES="$(attribute name <<<"$PERMISSIONS")"
  [ "$(grep -c . <<<"$PERMISSIONS")" = "$(grep -c . <<<"$NAMES")" ] \
    || PERMISSIONS_WHY="the manifest has a permission with no readable name"
fi

if [ -n "$PERMISSIONS_WHY" ]; then
  failed "removed permissions: $PERMISSIONS_WHY"
  failed "other permissions: $PERMISSIONS_WHY"
else
  found=""
  removed=""
  for permission in $REMOVED_PERMISSIONS; do
    removed="$removed${removed:+$'\n'}android.permission.$permission"
    if grep -qxF "android.permission.$permission" <<<"$NAMES"; then
      found="$found android.permission.$permission"
    fi
  done
  if [ -z "$found" ]; then
    pass "the manifest declares none of the removed permissions: $REMOVED_PERMISSIONS"
  else
    failed "the manifest declares removed permissions:$found"
  fi
  echo "Other permissions the manifest declares:"
  others="$(grep -vxF "$removed" <<<"$NAMES" | grep . | sort -u)"
  printf '%s\n' "${others:-none}"
fi

if ! dump config; then
  failed "page alignment in the bundle config: $WHY"
else
  alignment="$(sed -n 's/.*"alignment"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' <<<"$OUT")"
  if [ "$alignment" = PAGE_ALIGNMENT_16K ]; then
    pass "the bundle config asks for PAGE_ALIGNMENT_16K"
  else
    failed "the bundle config asks for ${alignment:-no page alignment}, not PAGE_ALIGNMENT_16K"
  fi
fi

LIBRARIES="$(grep -E '^[^/]+/lib/(arm64-v8a|x86_64)/.+\.so$' <<<"$ENTRIES" | sort)"

arm64="$(grep -c '/lib/arm64-v8a/' <<<"$LIBRARIES")"
if [ "${arm64:-0}" -gt 0 ]; then
  pass "arm64-v8a libraries in the bundle: $arm64"
else
  failed "arm64-v8a libraries in the bundle: 0, expected at least the SQLite driver's"
fi

# One file at a time, because two entries whose names differ only in case would share a file on macOS.
while IFS= read -r entry; do
  [ -n "$entry" ] || continue
  if ! command -v objdump >/dev/null 2>&1; then
    failed "$entry: objdump is not on PATH"
  elif ! unzip -p "$BUNDLE" "$entry" >"$TMP/library.so" 2>"$TMP/unzip.log"; then
    failed "$entry: unzip failed: $(head -n 3 "$TMP/unzip.log" | tr '\n' ' ')"
  elif ! headers="$(objdump -p "$TMP/library.so" 2>"$TMP/objdump.log")"; then
    failed "$entry: objdump failed: $(head -n 3 "$TMP/objdump.log" | tr '\n' ' ')"
  else
    # The smallest alignment of the LOAD segments, or nothing when one of them cannot be read.
    least="$(awk '
      $1 == "LOAD" {
        if ($(NF - 1) != "align" || $NF !~ /^2\*\*[0-9]+$/) unread = 1
        power = substr($NF, 4) + 0
        if (least == "" || power < least) least = power
      }
      END { if (!unread && least != "") print least }
    ' <<<"$headers")"
    if [ -z "$least" ]; then
      failed "$entry: objdump shows no LOAD alignment that can be read"
    elif [ "$least" -ge "$LEAST_ALIGNMENT" ]; then
      pass "$entry: smallest LOAD alignment 2**$least, needs 2**$LEAST_ALIGNMENT"
    else
      failed "$entry: smallest LOAD alignment 2**$least, needs 2**$LEAST_ALIGNMENT"
    fi
  fi
done <<<"$LIBRARIES"

if [ "$FAILED" != 0 ]; then
  echo "release-check: FAIL"
  exit 1
fi
echo "release-check: PASS"
