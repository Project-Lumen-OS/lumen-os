#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of the Lumen root node helper (platform/image/lumen_nodes.sh): each edit below takes one of its rules
# away (the caller, the declared list, the image's fence, the value and line limits, all-or-nothing, the answer, the
# journal); its host test (platform/image/test/nodes_test.sh) must turn red on each and pass unmutated. Edits are made
# on a copy; the tree is never changed.   sh platform/image/test/nodes_mutate.sh
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/nodes_mutate.XXXXXX") || exit 2
: "${W:?}"
trap 'rm -rf "$W"' EXIT
S=$G/platform/image/lumen_nodes.sh
PASS=0
FAIL=0
suite() { NODES_SCRIPT=$W/lumen_nodes.sh sh "$G/platform/image/test/nodes_test.sh" > "$W/out" 2>&1; }
# name old new: one exact text of the script replaced (it must be there exactly once)
mut() {
  name=$1; old=$2; new=$3
  if ! python3 -B - "$S" "$W/lumen_nodes.sh" "$old" "$new" <<'PY'
import sys
src, dst, old, new = sys.argv[1:5]
s = open(src, encoding="utf-8").read()
if s.count(old) != 1:
    sys.exit("edit: %r found %d times" % (old, s.count(old)))
open(dst, "w", encoding="utf-8").write(s.replace(old, new))
PY
  then FAIL=$((FAIL + 1)); echo "BROKEN $name (edit not applied)"; return; fi
  if suite; then FAIL=$((FAIL + 1)); echo "FAIL $name (test still green)"; else PASS=$((PASS + 1)); echo "ok   $name"; fi
}
cp "$S" "$W/lumen_nodes.sh"
if ! suite; then echo "FAIL unmutated test is red"; tail -20 "$W/out"; exit 1; fi

# the caller
mut any_package '    case "$1" in org.lumen.projector|org.lumen.*.projector) ;; *) continue ;; esac' ':'
mut two_word_names '    case "$1" in org.lumen.*.*.projector) continue ;; esac' ':'
mut any_signer '    case "$5" in platform|platform:*) ;; *) continue ;; esac' ':'
mut any_owner '    [ "$(stat -c %u "$d/req" 2>/dev/null)" = "$2" ] || continue' ':'
mut symlinked_request '    [ -f "$d/req" ] && [ ! -L "$d/req" ] && [ ! -L "$d" ] || continue' '    [ -f "$d/req" ] || continue'
mut any_token '    [ "$(sed -n 1p "$d/req")" = "req $req" ] || continue' ':'
mut answered_served_again 'case "$(getprop sys.lumen.nodes.done)" in "$req "*) exit 0 ;; esac' ':'
mut long_token '[ ${#1} -le 40 ]; }' '[ ${#1} -le 41 ]; }'
# the declared list
mut no_list '  if ! declared; then' '  if false; then'
mut nodes_undeclared '  is_declared node "$1" || { why=undeclared; return 1; }' ':'
mut props_undeclared '  is_declared prop "$1" || { why=undeclared; return 1; }' ':'
mut star_crosses_slash "seg='[^\\/]*'" "seg='.*'"
mut star_crosses_dot "seg='[^.]*'" "seg='.*'"
mut prefix_match '    printf '"'"'%s\n'"'"' "$2" | grep -qx -- "$rx" && return 0' '    printf '"'"'%s\n'"'"' "$2" | grep -q -- "^$rx" && return 0'
mut any_pattern "    case \"\$dpat\" in ''|*[!A-Za-z0-9_./*:-]*) continue ;; esac" ':'
# the image's fence
mut fence_roots '  case "$1" in /sys/*|/proc/sys/*) ;; *) return 1 ;; esac' ':'
mut fence_dotdot '  case "$1" in *..*|*//*) return 1 ;; esac' ':'
mut fence_storage '    */block/*|*/mmc*|*/mtd*|*/nvme*|*/sd[a-z]*|*/ufs*|*/scsi*|*/usb_storage*|*/i2c*|*/spi*|*/firmware*|*/debug*) return 1 ;;' ''
mut fence_dlp '    *dlp*|*factory*|*calib*|*efuse*|*/otp*|*flash*) return 1 ;;' ''
mut fence_power '    */power/state|*/power/disk|*/power/wake_lock*|*/new_device|*/delete_device|*/bind|*/unbind|*/uevent|*/remove|*/rescan) return 1 ;;' ''
mut fence_kernel '    */driver_override|*/modules_disabled|*/core_pattern|*/sysrq*|*/kexec*|*reboot*|*usermodehelper*|*panic*|*/modprobe) return 1 ;;' ''
mut no_real_path '  fenced_node "$real" || { why=fence; return 1; }' ':'
mut any_property '  case "$1" in persist.lumen.?*|sys.lumen.?*|vendor.lumen.?*) ;; *) why=fence; return 1 ;; esac' ':'
mut property_chars '  case "$1" in *[!a-z0-9_.]*|*..*|*.) why=fence; return 1 ;; esac' ':'
mut watchdog_props '  case "$1" in persist.lumen.core.*|sys.lumen.core.*) why=fence; return 1 ;; esac' ':'
# values and lines
mut long_property 'MAX_PROP_VALUE=91' 'MAX_PROP_VALUE=92'
mut long_value 'MAX_VALUE=256' 'MAX_VALUE=257'
mut more_lines 'MAX_LINES=32' 'MAX_LINES=33'
mut unprintable '    printable "$value" && [ -n "$value" ]' '    [ -n "$value" ]'
mut missing_node '  [ -f "$R$1" ] && [ -w "$R$1" ] || { why=missing; return 1; }' ':'
mut short_line '    [ "$rest" != "$l" ] && [ "$value" != "$rest" ] || { why=line; bad=1; break; }' ':'
mut any_verb '      *) why=verb; bad=1; break ;;' '      *) ;;'
# all or nothing, the answer, the journal
mut half_done '  if [ "$bad" = 1 ]; then' '  if [ "$bad" = 2 ]; then'
mut failure_unseen '      prop) setprop "$name" "$value" || { setprop sys.lumen.nodes.done "$req failed $n"; log "$req failed $n $name"; return; } ;;' '      prop) setprop "$name" "$value" ;;'
mut no_second_request '  [ "$next" = "$req" ] && break' '  break'
mut journal_unbounded 'KEEP_LOG=200' 'KEEP_LOG=300'
mut list_left 'rm -f "$TMPD/declared.tsv"' ':'

echo "nodes mutants: $PASS/$((PASS + FAIL)) killed"
[ "$FAIL" = 0 ]
