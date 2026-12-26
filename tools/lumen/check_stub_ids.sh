#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# check_stub_ids.sh APK...: an overlay with a folder stub (apps/overlays/tvsettings, apps/overlays/packageinstaller) names the resources of
# its system app by number alone (stub/ids.txt, linked as a stub library by ./gradlew app). With another number the overlay draws something else or
# nothing. So ask the apps of each new Android base:
#   sh tools/lumen/check_stub_ids.sh BASE/system/system_ext/priv-app/TvSettingsTwoPanel/TvSettingsTwoPanel.apk BASE/system/priv-app/PackageInstaller_tv/PackageInstaller_tv.apk
# It takes the newest aapt2 of ANDROID_HOME, or the one that AAPT2 names.
set -eu
die() { echo "check_stub_ids: $*" >&2; exit 1; }
[ $# -gt 0 ] || die "usage: check_stub_ids.sh APK..."
cd "$(dirname "$0")/../.."
AAPT2=${AAPT2:-$(ls -d "${ANDROID_HOME:-/nowhere}"/build-tools/*/aapt2 2>/dev/null | tail -1)}
[ -x "$AAPT2" ] || die "no aapt2 (set ANDROID_HOME or AAPT2)"
bad=0
for apk in "$@"; do
  package=$("$AAPT2" dump packagename "$apk") || die "aapt2 cannot read $apk"
  ids=$(grep -l "^$package:" apps/overlays/*/stub/ids.txt) || die "no overlay has a stub of $package"
  dump=$("$AAPT2" dump resources "$apk") || die "aapt2 cannot read $apk"
  while IFS= read -r line; do
    [ -n "$line" ] || continue
    name=${line%% = *}; name=${name#"$package":}
    id=0x7f${line##* = 0x00}
    if printf '%s\n' "$dump" | grep -q "resource $id $name\$"; then
      echo "ok   $id $name"
    else
      echo "BAD  $id $name ($package has: $(printf '%s\n' "$dump" | grep " $name\$" | head -1 | sed 's/^ *//'))"
      bad=1
    fi
  done < "$ids"
done
[ "$bad" = 0 ] || die "a stub does not fit this base: correct its ids.txt"
