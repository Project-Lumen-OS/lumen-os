#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The finished overlay of the package installer. That it is an overlay without code and static is asked when it is made (image-plan). This asks for
# what only this one has to have: both dialog themes for a television, where aapt2 may take one for a copy of the other, no texts, for the
# installer keeps its own translations, a priority above the overlay that the base makes by itself (1), and the font with its licence.
#   sh apps/overlays/packageinstaller/test/run.sh [APK]        without APK the one of ./gradlew apps
# With PI_APK=<PackageInstaller.apk of an image> the numbers in stub/ids.txt are compared with it.
set -eu
H=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$H/../../.." && pwd)
APK=${1:-$G/image-plan/build/apps/packages/INSTALLER.apk}
A="${ANDROID_HOME:?the Android SDK, ./gradlew sdk brings it}/build-tools/36.0.0/aapt2"
F=0
bad() { echo "FAIL $*"; F=$((F + 1)); }
ok() { echo "ok   $*"; }
R=$("$A" dump resources "$APK")
X=$("$A" dump xmltree --file AndroidManifest.xml "$APK")
for st in Theme.AlertDialogActivity Theme.AlertDialogActivity.NoActionBar; do
  blk=$(printf '%s\n' "$R" | awk -v n="style/$st" '$1 == "resource" { on = ($3 == n); next } on')
  for cf in television television-night; do
    if printf '%s\n' "$blk" | grep -q "($cf) (style)"; then ok "$st ($cf)"; else bad "$st has no ($cf) value: aapt2 took it for a copy, or it is missing"; fi
  done
done
if printf '%s\n' "$X" | grep -q 'targetPackage.*"com.android.packageinstaller"'; then ok "target"; else bad "not an overlay on com.android.packageinstaller"; fi
p=$(printf '%s\n' "$X" | sed -n 's/.*priority(0x[0-9a-f]*)=\([0-9]*\).*/\1/p' | head -1)
if [ -n "$p" ] && [ "$p" -gt 1 ]; then ok "priority $p"; else bad "priority '$p' is not above 1"; fi
if printf '%s\n' "$R" | grep -qE "^ +resource 0x[0-9a-f]+ string/"; then bad "it has texts"; else ok "no texts"; fi
L=$(unzip -l "$APK")
for f in res/font/lumen_inter.ttf assets/OFL-Inter.txt; do if echo "$L" | grep -q "$f"; then ok "$f"; else bad "no $f"; fi; done
if [ -n "${PI_APK:-}" ]; then
  D=$("$A" dump resources "$PI_APK")
  sed 's/^com.android.packageinstaller:\([^ ]*\) = 0x00\(.*\)$/\1 7f\2/' "$H/stub/ids.txt" > "${TMPDIR:-/tmp}/ids.$$"
  while read -r name id; do
    if echo "$D" | grep -qE "resource 0x$id $name\$"; then ok "stub $name"; else bad "stub $name is not 0x$id in $PI_APK"; fi
  done < "${TMPDIR:-/tmp}/ids.$$"
  rm -f "${TMPDIR:-/tmp}/ids.$$"
fi
[ $F = 0 ] || { echo "$F FAILED"; exit 1; }
echo "PASS the overlay of the package installer"
