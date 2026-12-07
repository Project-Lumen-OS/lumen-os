#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of vendors/xgimi/image/vendor_fast_connect.rc and its HB recipe rows against
# vendors/xgimi/image/test/vendor_fast_connect_test.sh: each edit below would start the service too early or never,
# start the wrong service, stop it, write the vendor's sysfs ourselves, or leave the file out of the HB image. The test
# must turn red on each, and pass unmutated.   sh vendors/xgimi/image/test/vendor_fast_connect_mutate.sh
set -u
G=$(cd "$(dirname "$0")/../../../.." && pwd)
RC=$G/vendors/xgimi/image/vendor_fast_connect.rc
STEPS=$G/devices/g0130/image/steps.tsv
TEST=$G/vendors/xgimi/image/test/vendor_fast_connect_test.sh
W=$(mktemp -d "${TMPDIR:-/tmp}/vfcmut.XXXXXX")
case "$W" in *[!A-Za-z0-9._/-]*) echo "temp dir path has unusual characters: $W"; exit 1 ;; esac
trap 'rm -rf "$W"' EXIT
PASS=0
FAIL=0
if ! sh "$TEST" "$RC" "$STEPS" >"$W/out" 2>&1; then echo "FAIL unmutated test is red"; tail -20 "$W/out"; exit 1; fi
# mut name rc|steps old new: the one place of OLD in that file becomes NEW
mut() {
  name=$1 which=$2
  case $which in rc) SRC=$RC ;; *) SRC=$STEPS ;; esac
  n=$(OLD=$3 awk 'BEGIN { RS = "\001"; o = ENVIRON["OLD"] } { s = $0; while ((i = index(s, o)) > 0) { c++; s = substr(s, i + length(o)) } } END { print c + 0 }' "$SRC")
  if [ "$n" != 1 ]; then FAIL=$((FAIL + 1)); echo "FAIL $name (found $n times)"; return; fi
  OLD=$3 NEW=$4 awk 'BEGIN { RS = "\001"; ORS = ""; o = ENVIRON["OLD"]; r = ENVIRON["NEW"] }
    { i = index($0, o); print substr($0, 1, i - 1) r substr($0, i + length(o)) }' "$SRC" >"$W/m"
  if cmp -s "$SRC" "$W/m"; then FAIL=$((FAIL + 1)); echo "FAIL $name (edit not applied)"; return; fi
  if [ "$which" = rc ]; then set -- "$W/m" "$STEPS"; else set -- "$RC" "$W/m"; fi
  if sh "$TEST" "$1" "$2" >"$W/out" 2>&1; then FAIL=$((FAIL + 1)); echo "FAIL $name (test still green)"
  else PASS=$((PASS + 1)); echo "ok   $name"; fi
}
mut early_boot rc 'on property:sys.boot_completed=1' 'on early-boot'
mut boot_zero rc 'on property:sys.boot_completed=1' 'on property:sys.boot_completed=0'
mut other_service rc '    start fast_connect' '    start wlan_dongle_detect'
mut stop_instead rc '    start fast_connect' '    stop fast_connect'
mut own_write rc '    start fast_connect' '    write /sys/bus/usb/devices/3-1/power/persist 1'
mut extra_restart rc '    start fast_connect' '    start fast_connect
    restart wlan_dongle_detect'
mut not_needed steps 'lumen	need	vendor_fast_connect.rc
' ''
mut not_installed steps 'lumen	install	0644	vendor_fast_connect.rc	{sys}/etc/init/vendor_fast_connect.rc
' ''
mut wrong_place steps '{sys}/etc/init/vendor_fast_connect.rc' '{sys}/etc/xgimi/vendor_fast_connect.rc'
mut diag_only steps 'lumen	install	0644	vendor_fast_connect.rc' 'diag	install	0644	vendor_fast_connect.rc'
mut no_line_guard steps 'lumen	line	vendor_fast_connect.rc	    start fast_connect
' ''
echo "vendor_fast_connect_mutate: $PASS killed, $FAIL survived or broken"
[ "$FAIL" -eq 0 ]
