#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the image rule for the boot side of the Google services add-on (tools/lumen/inputs.py gapps, a
# rule of the Z9X self-build's input check) on its own: run on the tree's lumen_gapps_addon.sh, then on copies with one
# forbidden change each. The tree's script must pass, every copy must be refused. On the Mac, no projector:
#   bash release/ota/test/gapps_preflight.sh
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
GSI=$(cd "$HERE/../../.." && pwd)
WORK=$(mktemp -d "${TMPDIR:-/tmp}/gapps_preflight.XXXXXX") || exit 1
trap 'rm -rf "$WORK"' EXIT
PASS=0; FAIL=0
prep() {  # NAME: a tree copy with what the preflight reads (gapps_allow.py reads tools/lumen/nogms_remove.txt)
  rm -rf "$WORK/$1"; mkdir -p "$WORK/$1/release/ota" "$WORK/$1/tools/lumen"
  cp -R "$GSI/release/ota/image" "$WORK/$1/release/ota/image"; cp "$GSI/release/ota/gapps_allow.py" "$WORK/$1/release/ota/"
  cp "$GSI/tools/lumen/nogms_remove.txt" "$WORK/$1/tools/lumen/"
}
run() { (cd "$WORK" && python3 -B "$GSI/tools/lumen/inputs.py" gapps "$WORK/$1/release/ota/image" "$WORK/$1" 2>&1); }
want_ok() {
  prep tree; o=$(run tree)
  case "$o" in *"gapps ok"*) PASS=$((PASS + 1)); echo "ok   tree passes" ;;
    *) FAIL=$((FAIL + 1)); echo "FAIL tree refused: $o" ;; esac
}
# refused NAME SED-EXPRESSION: the tree's lumen_gapps_addon.sh changed by the expression must be refused
refused() {
  prep "$1"; s=$WORK/$1/release/ota/image/lumen_gapps_addon.sh
  sed -i.bak "$2" "$s"; rm -f "$s.bak"
  if cmp -s "$s" "$GSI/release/ota/image/lumen_gapps_addon.sh"; then FAIL=$((FAIL + 1)); echo "FAIL $1: the change did not apply"; return; fi
  o=$(run "$1")
  case "$o" in *"gapps ok"*) FAIL=$((FAIL + 1)); echo "FAIL $1 passed the check" ;;
    *ERROR*) PASS=$((PASS + 1)); echo "ok   $1 refused (${o#*ERROR })" ;;
    *) FAIL=$((FAIL + 1)); echo "FAIL $1: $o" ;; esac
}
want_ok
refused write_elsewhere 's|^glog "ok: \$n files (\$fs)"$|glog "ok: $n files ($fs)"; echo x > "$R/metadata/other"|'
refused log_on_data 's|^LOG=\$R/metadata/lumen_gapps_addon/log.txt|LOG=$R/data/lumen_gapps_addon.log|'
refused log_other_dir 's|^LOG=\$R/metadata/lumen_gapps_addon/log.txt|LOG=$R/metadata/log.txt|'
refused marker_other_dir 's|^OFF=\$R/metadata/lumen_gapps_addon/off|OFF=$R/metadata/off|'
refused extra_rm 's|^glog "ok: \$n files (\$fs)"$|rm -f "$OFF"; glog "ok: $n files ($fs)"|'
refused extra_cp 's|^glog "ok: \$n files (\$fs)"$|cp "$LOG" "$OFF"; glog "ok: $n files ($fs)"|'
refused tee_write 's|^glog "ok: \$n files (\$fs)"$|echo x \| tee "$R/x"; glog "ok: $n files ($fs)"|'
refused append_elsewhere 's|2>/dev/null >> "\$LOG"|2>/dev/null >> "$R/metadata/other.txt"|'
refused rw_mount 's|ro,nosuid,nodev,context=\$CTX "\$dev"|rw,nosuid,nodev,context=$CTX "$dev"|'
refused persist_prop 's|^  setprop sys.lumen.gapps_addon "\$1"$|  setprop persist.lumen.gapps "$1"|'
refused persist_signal 's|^  setprop sys.lumen.gapps "\$sv"$|  setprop persist.lumen.gapps "$sv"|'
refused other_prop 's|^  setprop sys.lumen.gapps "\$sv"$|  setprop sys.lumen.gapps "$sv"; setprop sys.lumen.other x|'
echo "gapps_preflight: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
