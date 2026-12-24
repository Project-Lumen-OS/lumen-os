#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The finished overlay of the system UI: it has two values and nothing else. The volume panel stands on the right in every direction of
# writing, and it asks for no blur, for that would put the video under it through the graphics processor, and it blinks.
#   sh apps/overlays/systemui/test/run.sh [APK]        without APK the one of ./gradlew apps
# With SYSUI_APK=<SystemUI of an image> it is asked whether that one has the value that is replaced.
set -eu
G=$(cd "$(dirname "$0")/../../../.." && pwd)
APK=${1:-$G/image-plan/build/apps/packages/SYSTEM.apk}
A="${ANDROID_HOME:?the Android SDK, ./gradlew sdk brings it}/build-tools/36.0.0/aapt2"
F=0
bad() { echo "FAIL $*"; F=$((F + 1)); }
ok() { echo "ok   $*"; }
R=$("$A" dump resources "$APK")
value() { printf '%s\n' "$2" | awk -v r="$1" '$1 == "resource" { on = ($3 == r); next } on && $1 == "()" { print $2; exit }'; }
if "$A" dump xmltree --file AndroidManifest.xml "$APK" | grep -q 'targetPackage.*"com.android.systemui"'; then ok "target"; else bad "not an overlay on com.android.systemui"; fi
n=$(printf '%s\n' "$R" | grep -cE '^ +resource 0x' || true)
if [ "$n" = 2 ]; then ok "two values"; else bad "$n values"; fi
b=$(value bool/config_volumeDialogUseBackgroundBlur "$R")
if [ "$b" = false ]; then ok "no blur"; else bad "config_volumeDialogUseBackgroundBlur is '$b', and it has to be false"; fi
# 21 = right|center_vertical. A value with start or end would change sides with the direction of writing.
v=$(value integer/volume_dialog_gravity "$R")
if [ "$v" = 21 ]; then ok "on the right"; else bad "volume_dialog_gravity is '$v', and it has to be 21"; fi
if [ -n "${SYSUI_APK:-}" ]; then
  t=$(value integer/volume_dialog_gravity "$("$A" dump resources "$SYSUI_APK")")
  if [ -n "$t" ]; then ok "replaces $t"; else bad "$SYSUI_APK has no integer/volume_dialog_gravity, so the overlay does nothing"; fi
fi
[ $F = 0 ] || { echo "$F FAILED"; exit 1; }
echo "PASS the overlay of the system UI"
