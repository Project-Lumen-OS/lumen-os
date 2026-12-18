#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# tmdb_key_test.sh: Lumen Home carries the TMDB key in the APK of EVERY model, and no other APK does. Home's posters,
# showcase and Continue art need assets/tmdb_key (apps/home tmdb/TmdbKey); a Home built without it silently shows none.
# The Z9X pins got the key through tools/release/gate.py only, the other models' apps come from the one APK task
# (build-logic ApkSetTask), which handed TMDB_KEY_FILE to nobody on purpose and, when a host had it in its environment,
# to every APK of the model. The task now gives the key to the apps of TMDB_KEY_APPS (apps/home) and takes it from
# TMDB_KEY_FILE, else -Plumen.tmdbKeyFile, else ~/.lumen-keys/tmdb.txt:
#   1. Home of an RS30 (g0125), an X50 (g0111) and an HB (g0130) model carries the key from TMDB_KEY_FILE, byte for byte
#   2. another app of the same model (LumenSetup) built in the same environment carries none
#   3. -Plumen.tmdbKeyFile does it without the environment variable
#   4. TMDB_KEY_FILE set empty means no key: the build is green and Home has none (what a keyless proof says)
#   5. a key file that cannot be read stops the build: a release never gets a silent keyless Home
#   bash build-logic/test/tmdb_key_test.sh
# The key is a made-up 32-digit hex word. Needs the APK step's Android SDK and a JDK like apk_order_test.sh (exit 77
# = SKIP without them).
set -eu
G=$(cd "$(dirname "$0")/../.." && pwd)
SDK=${ANDROID_SDK:-$HOME/Library/Android/sdk}
BT=${BUILD_TOOLS:-$SDK/build-tools/36.0.0}
[ -x "$BT/d8" ] && [ -f "$SDK/platforms/${PLATFORM:-android-34}/android.jar" ] || { echo "SKIP: no Android SDK at $SDK"; exit 77; }
if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
  JAVA_HOME=$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17 2>/dev/null || true)
fi
[ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ] || { echo "SKIP: no JDK (JAVA_HOME)"; exit 77; }
export JAVA_HOME
T=$(mktemp -d "${TMPDIR:-/tmp}/tmdb_key.XXXXXX")
: "${T:?}"
trap 'rm -rf "$T"' EXIT
n=0 fails=0
ok() { n=$((n + 1)); echo "ok   $1"; }
bad() { n=$((n + 1)); fails=$((fails + 1)); echo "FAIL $1"; }

WORD=0123456789abcdef0123456789abcdef
printf '%s\nthe rest of the line is not the key\n' "$WORD" > "$T/key.txt"

# apk OUTNAME MODEL APP [gradle options]: the one APK task of a model (test key); the environment is the caller's
apk() {
  local out=$1 m=$2 app=$3; shift 3
  (cd "$G" && ./gradlew --no-daemon --console=plain -q apk -Pmodel="$m" -Papp="$app" "-Plumen.apksOut=$T/$out" "$@") > "$T/$out.log" 2>&1
}
carried() { unzip -Z1 "$1" 2> /dev/null | grep -qx 'assets/tmdb_key'; }
word() { unzip -p "$1" assets/tmdb_key 2> /dev/null; }

# ---- 1. Home of three families, key from TMDB_KEY_FILE
for m in g0125 g0111 g0130; do
  if TMDB_KEY_FILE="$T/key.txt" apk "home_$m" "$m" LumenHome; then
    if carried "$T/home_$m/LumenHome.apk" && [ "$(word "$T/home_$m/LumenHome.apk")" = "$WORD" ]; then ok "$m: LumenHome carries the key, the first word of the file"
    else bad "$m: LumenHome has no assets/tmdb_key (or another word)"; fi
  else bad "$m: LumenHome build failed"; tail -8 "$T/home_$m.log"; fi
done

# ---- 2. no other APK carries it
if TMDB_KEY_FILE="$T/key.txt" apk setup g0125 LumenSetup; then
  if carried "$T/setup/LumenSetup.apk"; then bad "LumenSetup carries the TMDB key (the key reaches every APK of a host that has it in its environment)"
  else ok "LumenSetup of the same model carries no key"; fi
else bad "LumenSetup build failed"; tail -8 "$T/setup.log"; fi

# ---- 3. -Plumen.tmdbKeyFile without the environment variable
if env -u TMDB_KEY_FILE bash -c 'cd "$1" && ./gradlew --no-daemon --console=plain -q apk -Pmodel=g0111 -Papp=LumenHome "-Plumen.apksOut=$2/prop" "-Plumen.tmdbKeyFile=$2/key.txt"' _ "$G" "$T" > "$T/prop.log" 2>&1; then
  if carried "$T/prop/LumenHome.apk" && [ "$(word "$T/prop/LumenHome.apk")" = "$WORD" ]; then ok "-Plumen.tmdbKeyFile gives Home the key"
  else bad "-Plumen.tmdbKeyFile: Home has no key"; fi
else bad "-Plumen.tmdbKeyFile: build failed"; tail -8 "$T/prop.log"; fi

# ---- 4. an empty TMDB_KEY_FILE is "no key"
if TMDB_KEY_FILE= apk none g0125 LumenHome "-Plumen.tmdbKeyFile=$T/key.txt"; then
  if carried "$T/none/LumenHome.apk"; then bad "an empty TMDB_KEY_FILE still packed a key"; else ok "an empty TMDB_KEY_FILE: green build, Home without a key"; fi
else bad "an empty TMDB_KEY_FILE: build failed"; tail -8 "$T/none.log"; fi

# ---- 5. an unreadable key file stops the build
if TMDB_KEY_FILE="$T/missing.txt" apk gone g0125 LumenHome; then bad "a missing key file built a Home anyway"
else
  if grep -q 'TMDB_KEY_FILE is not readable' "$T/gone.log"; then ok "a key file that cannot be read stops the build"
  else bad "the build failed for another reason"; tail -8 "$T/gone.log"; fi
fi
echo "$n checks, $fails failed"
[ "$fails" = 0 ]
