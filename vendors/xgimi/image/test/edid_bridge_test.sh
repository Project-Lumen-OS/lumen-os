#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the EDID bridge (vendors/xgimi/image/lumen_edid.sh) on a fake root: getprop / setprop / mount /
# umount / chcon / chown are shims that log, the vendor's tv folder holds EDID-sized files (one a link into G0000 as
# on the HB). Checks: the model gate, the stock copy (names, sizes, never while bound), the gate of a bind (stock name,
# stock size, at most 5 bytes, none in the base block, nothing mounted when refused), the binds on the real paths from a
# read-only tmpfs, unbind ("was"), bad requests unanswered.   sh vendors/xgimi/image/test/edid_bridge_test.sh
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../../.." && pwd)
SCRIPT="${EDID_BRIDGE_SCRIPT:-$G/vendors/xgimi/image/lumen_edid.sh}"
RC="$G/vendors/xgimi/image/lumen_edid.rc"
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_edid.XXXXXX") && [ -d "$W" ] || { echo "FAIL cannot create a temp dir" >&2; exit 2; }
trap 'rm -rf "$W"' EXIT
R=$W/root
B=$W/bin
mkdir -p "$B" "$W/props" "$R/proc" "$R/dev/lumen_edid/new" "$R/dev/lumen_edid/stock" "$R/mnt"
: > "$R/proc/mounts"
LOG=$W/log
cat > "$B/getprop" <<EOF
#!/bin/sh
cat "$W/props/\$1" 2>/dev/null || true
EOF
cat > "$B/setprop" <<EOF
#!/bin/sh
printf '%s' "\$2" > "$W/props/\$1"
EOF
cat > "$B/mount" <<EOF
#!/bin/sh
echo "mount \$*" >> "$LOG"
case "\$*" in "-t tmpfs "*) mkdir -p "\$6"; echo "lumen_edid \$6 tmpfs rw 0 0" >> "$R/proc/mounts" ;; esac
exit 0
EOF
cat > "$B/umount" <<EOF
#!/bin/sh
echo "umount \$*" >> "$LOG"
grep -v " \$2 " "$R/proc/mounts" > "$R/proc/mounts.new" || true
mv "$R/proc/mounts.new" "$R/proc/mounts"
exit 0
EOF
for c in chcon chown; do printf '#!/bin/sh\necho "%s $*" >> "%s"\n' "$c" "$LOG" > "$B/$c"; done
chmod +x "$B"/*
PATH=$B:$PATH
export PATH

pass=0; fail=0
check() {
  if eval "$2"; then pass=$((pass + 1)); else echo "FAIL $1" >&2; fail=$((fail + 1)); fi
}

# an EDID-sized file: 256 bytes, byte k = k mod 251 (no two equal neighbours of interest)
edid() {
  i=0; : > "$1"
  while [ "$i" -lt "$2" ]; do printf "\\$(printf '%03o' $((i % 251)))" >> "$1"; i=$((i + 1)); done
}
# changes byte $2 (1-based) of file $1 to the octal value $3
poke() { printf "\\$3" | dd of="$1" bs=1 seek=$(($2 - 1)) count=1 conv=notrunc 2>/dev/null; }

TV=$R/mnt/vendor/xgimiconfig/H0063/tv
mkdir -p "$TV" "$R/mnt/vendor/xgimiconfig/G0000/tv"
edid "$TV/edid14_1.bin" 256
edid "$R/mnt/vendor/xgimiconfig/G0000/tv/edid21_2.bin" 256
ln -s ../../G0000/tv/edid21_2.bin "$TV/edid21_2.bin"
edid "$TV/edid21_freesync_3.bin" 384
edid "$TV/edid99_1.bin" 100
edid "$TV/hdcp_key.bin" 256
echo x > "$TV/edid_cfg.ini"

run() {   # run REQ: one request, prints the answer
  printf '%s' "$1" > "$W/props/sys.lumen.edid.req"
  rm -f "$W/props/sys.lumen.edid.done"
  LUMEN_EDID_ROOT=$R sh "$SCRIPT"
  cat "$W/props/sys.lumen.edid.done" 2>/dev/null || true
}

printf 'G0082' > "$W/props/ro.boot.xgimi.modelname"
check "another model is refused" '[ "$(run stock-a1)" = "stock-a1 refused" ]'
printf 'H0063' > "$W/props/ro.boot.xgimi.modelname"
check "bad requests get no answer" '[ -z "$(run "stock a")" ] && [ -z "$(run "")" ] && [ -z "$(run "stock-$(printf %040d 0)")" ]'
check "an unknown verb is refused" '[ "$(run nope-1)" = "nope-1 refused" ]'

check "stock copies the three EDID files only" '[ "$(run stock-a2)" = "stock-a2 ok 3" ] \
  && [ "$(ls "$R/dev/lumen_edid/stock" | tr "\n" " ")" = "edid14_1.bin edid21_2.bin edid21_freesync_3.bin " ] \
  && cmp -s "$TV/edid21_freesync_3.bin" "$R/dev/lumen_edid/stock/edid21_freesync_3.bin" \
  && cmp -s "$R/mnt/vendor/xgimiconfig/G0000/tv/edid21_2.bin" "$R/dev/lumen_edid/stock/edid21_2.bin"'

N=$R/dev/lumen_edid/new
S=$R/dev/lumen_edid/stock
newcopy() { cp "$S/$1" "$N/$1"; }
: > "$LOG"
newcopy edid14_1.bin; poke "$N/edid14_1.bin" 100 377
check "a change in the base block is refused, nothing mounted" '[ "$(run bind-b1)" = "bind-b1 refused" ] && [ ! -s "$LOG" ]'
newcopy edid14_1.bin
for o in 140 141 159 160 200 256; do poke "$N/edid14_1.bin" $o 377; done
check "six changed bytes are refused" '[ "$(run bind-b2)" = "bind-b2 refused" ] && [ ! -s "$LOG" ]'
rm -f "$N"/*; cp "$S/edid14_1.bin" "$N/edid14_9.bin"
check "a name outside the inputs is refused" '[ "$(run bind-b3)" = "bind-b3 refused" ]'
rm -f "$N"/*; edid "$N/edid14_1.bin" 384
check "another size is refused" '[ "$(run bind-b4)" = "bind-b4 refused" ]'
rm -f "$N"/*; cp "$TV/hdcp_key.bin" "$N/hdcp_key.bin"
check "a non EDID file is refused" '[ "$(run bind-b5)" = "bind-b5 refused" ]'
cp "$TV/hdcp_key.bin" "$S/hdcp_key.bin"   # even with a stock copy of that name (a tampered stock folder)
check "a non EDID name is refused even with a stock copy" '[ "$(run bind-b7)" = "bind-b7 refused" ] && [ ! -s "$LOG" ]'
rm -f "$S/hdcp_key.bin"
rm -f "$N"/*
check "an empty inbox is refused" '[ "$(run bind-b6)" = "bind-b6 refused" ] && [ ! -s "$LOG" ]'

for f in edid14_1.bin edid21_2.bin edid21_freesync_3.bin; do
  newcopy $f; poke "$N/$f" 140 015; poke "$N/$f" 159 017; poke "$N/$f" 256 001
done
REAL2=$(readlink -f "$TV/edid21_2.bin")
check "bind: the copies from a read-only tmpfs over the real vendor paths" '[ "$(run bind-c1)" = "bind-c1 ok 3" ] \
  && grep -qx "mount -t tmpfs -o mode=0755,size=64k lumen_edid $R/mnt/lumen_edid" "$LOG" \
  && grep -qx "mount -o remount,ro $R/mnt/lumen_edid" "$LOG" \
  && grep -qx "mount -o bind,ro $R/mnt/lumen_edid/edid14_1.bin $(readlink -f "$TV/edid14_1.bin")" "$LOG" \
  && grep -qx "mount -o bind,ro $R/mnt/lumen_edid/edid21_2.bin $REAL2" "$LOG" \
  && [ "$(grep -c "^mount -o bind,ro" "$LOG")" -eq 3 ] \
  && cmp -s "$N/edid21_2.bin" "$R/mnt/lumen_edid/edid21_2.bin" \
  && [ "$(wc -l < "$R/dev/lumen_edid/bound.txt")" -eq 3 ]'
check "the tmpfs is mounted before any bind and made read-only first" '[ "$(grep -n "" "$LOG" | grep "tmpfs" | cut -d: -f1)" -lt "$(grep -n "remount,ro" "$LOG" | cut -d: -f1)" ] \
  && [ "$(grep -n "remount,ro" "$LOG" | cut -d: -f1)" -lt "$(grep -n "bind,ro" "$LOG" | head -1 | cut -d: -f1)" ]'

edid "$TV/edid14_1.bin" 384   # the vendor path now shows something else: the stock copy must not change
check "stock while bound keeps the copies of before the bind" '[ "$(run stock-d1)" = "stock-d1 ok 3" ] \
  && [ "$(wc -c < "$S/edid14_1.bin")" -eq 256 ]'
edid "$TV/edid14_1.bin" 256

: > "$LOG"
check "a second bind first takes the first one away" '[ "$(run bind-e1)" = "bind-e1 ok 3" ] \
  && [ "$(grep -c "^umount -l" "$LOG")" -eq 4 ] && [ "$(grep -c "^mount -o bind,ro" "$LOG")" -eq 3 ]'
: > "$LOG"
check "unbind takes every bind and the tmpfs away and says was" '[ "$(run unbind-f1)" = "unbind-f1 ok was" ] \
  && grep -qx "umount -l $REAL2" "$LOG" && grep -qx "umount -l $R/mnt/lumen_edid" "$LOG" \
  && [ ! -e "$R/dev/lumen_edid/bound.txt" ] && ! grep -q lumen_edid "$R/proc/mounts"'
check "a second unbind has nothing to take" '[ "$(run unbind-f2)" = "unbind-f2 ok" ]'
check "after unbind stock is copied again" '[ "$(run stock-g1)" = "stock-g1 ok 3" ]'
rm -rf "$TV"
check "no tv folder: none" '[ "$(run stock-g2)" = "stock-g2 none" ]'

check "rc: root oneshot on the request prop after boot, the inbox for the system uid" 'grep -qx "service lumen_edid /system/bin/sh /system/etc/lumen/lumen_edid.sh" "$RC" \
  && grep -qx "on property:sys.lumen.edid.req=\* && property:sys.boot_completed=1" "$RC" \
  && grep -qx "    mkdir /dev/lumen_edid/new 0770 system system" "$RC" \
  && grep -qx "    seclabel u:r:su:s0" "$RC" && grep -qx "    oneshot" "$RC" && grep -qx "    disabled" "$RC"'
check "the script writes no vendor file and calls no vendor tool" '! grep -nE "^[^#]*(> *\"?\\\$TV|dd |/vendor/bin|service call|cmd )" "$SCRIPT"'

echo "edid_bridge_test: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
