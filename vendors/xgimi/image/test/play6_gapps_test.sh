#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Test of devices/g0058/image/lumen_gapps.sh: a Play 6 whose owner has added Google services has them in the partition lumen_gapps, and at every start this script
# lays them over /system, all of them or none. The paths of the script are moved below a made-up root, the partition is a directory there, and the stubs of
# release/ota/test/stubs stand in for mount, umount, setprop and log. No projector, no file of Google.
# Run: bash vendors/xgimi/image/test/play6_gapps_test.sh
set -u
G=$(cd "$(dirname "$0")/../../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_play6_gapps.XXXXXX") && W=$(cd "$W" && pwd) || exit 1
trap 'rm -rf "$W"' EXIT
mkdir -p "$W/bin"
for f in mount umount setprop log; do cp "$G/release/ota/test/stubs/$f" "$W/bin/$f"; done
chmod 755 "$W/bin/"*
sed -e 's#^G=/dev/#G=$R/dev/#' -e 's#^M=/mnt/#M=$R/mnt/#' -e 's#/cache/lumen_gapps_off#$R/cache/lumen_gapps_off#g' -e 's#\[ ! -b "\$G" \]#[ ! -e "$G" ]#' \
  -e 's#"/system/\$d"#"$R/system/$d"#g' -e 's#:/system/\$d#:$R/system/$d#g' -e 's#done_list="/system/#done_list="$R/system/#' "$G/devices/g0058/image/lumen_gapps.sh" > "$W/lumen_gapps.sh"
! grep -v '^#' "$W/lumen_gapps.sh" | grep -E '(^|[^R])/(dev/block|mnt|cache|system/\$)' | grep -v 'give_up "/system' || { echo "FAIL a path of the script is not moved"; exit 1; }

n=0; fails=0
case_of() {  # NAME: a new root with a filled partition and with every folder of /system that it fills
  NAME=$1; R=$W/$1; T=$R/.t; P=$R/dev/block/mapper/lumen_gapps; n=$((n + 1))
  mkdir -p "$T" "$R/cache" "$P/product/app/One" "$P/system_ext/etc/permissions" "$P/lost+found" "$R/system/product/app" "$R/system/system_ext/etc/permissions" "$R/system/priv-app"
  : > "$T/props"; echo apk > "$P/product/app/One/One.apk"; echo xml > "$P/system_ext/etc/permissions/one.xml"; echo 14_test > "$P/gmsversion"
}
start() { env R="$R" Z9X_T="$T" PATH="$W/bin:$PATH" sh "$W/lumen_gapps.sh" > "$T/out" 2>&1 || bad "the script ended with $?: $(cat "$T/out")"; }
bad() { echo "FAIL $NAME: $*"; fails=$((fails + 1)); }
says() { grep -qxF "sys.lumen.gapps=$1" "$T/props" || bad "sys.lumen.gapps is not $1: $(cat "$T/props")"; }
nothing_mounted() { [ ! -s "$T/mounts" ] || bad "still mounted: $(cat "$T/mounts")"; ! grep -q gmsversion "$T/props" || bad "the version of Google is set"; }

case_of no_partition; rm -rf "$P"; start; says none; nothing_mounted
case_of switched_off; : > "$R/cache/lumen_gapps_off"; start; says off; nothing_mounted
case_of no_file_system; : > "$T/mount_fail_ext4"; start; says mount_failed; nothing_mounted

case_of mounted; start; says mounted:2
grep -qxF "$R/mnt/lumen_gapps ext4 $P ro,nodev,nosuid,noatime" "$T/mounts" || bad "the partition is not mounted read-only: $(cat "$T/mounts")"
for d in product/app system_ext/etc/permissions; do
  grep -qxF "$R/system/$d overlay - ro,lowerdir=$R/mnt/lumen_gapps/$d:$R/system/$d" "$T/mounts" || bad "no overlay of $d: $(cat "$T/mounts")"
done
grep -qxF ro.com.google.gmsversion=14_test "$T/props" || bad "the version of Google is not set"

# one fault, and nothing of Google is there: half of it would stop the start
case_of a_file_elsewhere; echo x > "$P/stray.bin"; start; says bad:stray.bin; nothing_mounted
case_of no_such_folder_in_system; rm -rf "$R/system/product/app"; start; says "bad:/system/product/app missing"; nothing_mounted
case_of an_overlay_fails; echo system_ext/etc/permissions > "$T/overlay_fail"; start; says "bad:overlay system_ext/etc/permissions"; nothing_mounted

echo "play6_gapps_test: $n cases, $fails failed"
[ "$fails" = 0 ]
