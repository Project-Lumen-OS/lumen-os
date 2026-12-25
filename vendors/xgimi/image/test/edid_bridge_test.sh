#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the EDID bridge (vendors/xgimi/image/lumen_edid.sh) on a fake root: getprop / setprop / mount /
# umount / chcon / chown are shims that log, the vendor's tv folder holds EDID-sized files (one a link into G0000 as
# on the HB). Checks: the model gate, the stock copy (names, sizes, never while bound), the gate of a bind (stock name,
# stock size, at most 5 bytes, none in the base block, at most 32 files, nothing mounted when refused), the binds on the
# real paths from a read-only tmpfs that holds 32 copies at any page size (an X50 Ultra's 25 files: a user report), unbind
# ("was"), bad requests unanswered, a request that comes while the script runs served before it exits, and the bridge's
# own log (every refusal and failure with its reason and the failing command's words, capped, readable by the app's
# group).   sh vendors/xgimi/image/test/edid_bridge_test.sh
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../../.." && pwd)
SCRIPT="${EDID_BRIDGE_SCRIPT:-$G/vendors/xgimi/image/lumen_edid.sh}"
RC="$G/vendors/xgimi/image/lumen_edid.rc"
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_edid.XXXXXX") && [ -d "$W" ] || { echo "FAIL cannot create a temp dir" >&2; exit 2; }
: "${W:?}"
trap 'rm -rf "$W"' EXIT
R=$W/root
B=$W/bin
mkdir -p "$B" "$W/props" "$R/proc" "$R/dev/lumen_edid/new" "$R/dev/lumen_edid/stock" "$R/mnt"
: > "$R/proc/mounts"
LOG=$W/log
BLOG=$R/dev/lumen_edid/log.txt
cat > "$B/getprop" <<EOF
#!/bin/sh
cat "$W/props/\$1" 2>/dev/null || true
EOF
# the app's next request right after an answer (W/next): it comes while the script still runs
cat > "$B/setprop" <<EOF
#!/bin/sh
printf '%s' "\$2" > "$W/props/\$1"
if [ "\$1" = sys.lumen.edid.done ] && [ -f "$W/next" ]; then mv "$W/next" "$W/props/sys.lumen.edid.req"; fi
EOF
# W/fail_tmpfs: the tmpfs mount fails the way the kernel says it
cat > "$B/mount" <<EOF
#!/bin/sh
echo "mount \$*" >> "$LOG"
if [ -f "$W/fail_tmpfs" ]; then
  case "\$*" in "-t tmpfs "*) echo "mount: '\$5'->'\$6': No space left on device" >&2; exit 1 ;; esac
fi
if [ -f "$W/fail_bind" ]; then
  case "\$*" in "-o bind,ro "*/edid21_2.bin) echo "mount: '\$3'->'\$4': Permission denied" >&2; exit 1 ;; esac
fi
case "\$*" in "-t tmpfs "*) mkdir -p "\$6"; echo "\$5 \$6 tmpfs rw 0 0" >> "$R/proc/mounts" ;; esac
# a remount changes the tmpfs's mode in the mount table (dvstate reads it)
case "\$2" in
  remount,ro) sed "s# \$3 tmpfs rw # \$3 tmpfs ro #" "$R/proc/mounts" > "$R/proc/mounts.new"; mv "$R/proc/mounts.new" "$R/proc/mounts" ;;
  remount,rw) sed "s# \$3 tmpfs ro # \$3 tmpfs rw #" "$R/proc/mounts" > "$R/proc/mounts.new"; mv "$R/proc/mounts.new" "$R/proc/mounts" ;;
esac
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
nomount() { ! grep -q "^mount" "$LOG"; }

# an EDID-sized file: 256 bytes, byte k = k mod 251 (no two equal neighbours of interest)
edid() {
  i=0; : > "$1"
  while [ "$i" -lt "$2" ]; do printf "\\$(printf '%03o' $((i % 251)))" >> "$1"; i=$((i + 1)); done
}
# changes byte $2 (1-based) of file $1 to the octal value $3
poke() { printf "\\$3" | dd of="$1" bs=1 seek=$(($2 - 1)) count=1 conv=notrunc 2>/dev/null; }
# the tmpfs of the copies holds 32 files of one 64 KiB page each and their inodes (tmpfs counts whole pages)
tmpfs_holds_32() {
  o=$(grep "^mount -t tmpfs" "$LOG" | head -1 | cut -d' ' -f5)
  s=$(echo "$o" | tr ',' '\n' | sed -n 's/^size=//p')
  case "$s" in
    *k) b=$((${s%k} * 1024)) ;;
    *m) b=$((${s%m} * 1048576)) ;;
    *g) b=$((${s%g} * 1073741824)) ;;
    '') return 1 ;;
    *) b=$s ;;
  esac
  n=$(echo "$o" | tr ',' '\n' | sed -n 's/^nr_inodes=//p')
  [ "$b" -ge $((32 * 65536)) ] && { [ -z "$n" ] || [ "$n" -ge 33 ]; }
}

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

MODEL=$W/props/ro.boot.xgimi.modelname
CAP=$W/props/ro.lumen.cap.edid_bridge
printf 'H0063 G0111 G0100' > "$W/props/ro.lumen.models"
printf yes > "$CAP"
printf 'G0082' > "$MODEL"
check "a projector that the image is not for is refused" '[ "$(run stock-a1)" = "stock-a1 refused" ] && grep -q "stock-a1: this image is not for model .G0082.$" "$BLOG"'
check "the log names each request when it starts (the app reads it as the sign that the bridge runs)" 'grep -q "stock-a1: request (model G0082)$" "$BLOG" \
  && [ "$(grep -n "stock-a1: " "$BLOG" | head -1 | cut -d: -f1)" -lt "$(grep -n "stock-a1: answer" "$BLOG" | cut -d: -f1)" ]'
printf 'H0063' > "$MODEL"
for word in no ""; do
  printf "$word" > "$CAP"
  check "a model without the bridge (ro.lumen.cap.edid_bridge=$word) is refused" '[ "$(run stock-a0)" = "stock-a0 refused" ] && grep -q "stock-a0: model .H0063. has no EDID bridge$" "$BLOG"'
done
printf yes > "$CAP"
check "bad requests get no answer" '[ -z "$(run "stock a")" ] && [ -z "$(run "")" ] && [ -z "$(run "stock-$(printf %040d 0)")" ]'
check "an unknown verb is refused" '[ "$(run nope-1)" = "nope-1 refused" ]'
check "the log is readable by the app group only" '[ "$(ls -l "$BLOG" | cut -c1-10)" = "-rw-r-----" ] \
  && grep -qx "chown root:system $BLOG" "$LOG"'

check "stock copies the three EDID files only" '[ "$(run stock-a2)" = "stock-a2 ok 3" ] \
  && [ "$(ls "$R/dev/lumen_edid/stock" | tr "\n" " ")" = "edid14_1.bin edid21_2.bin edid21_freesync_3.bin " ] \
  && cmp -s "$TV/edid21_freesync_3.bin" "$R/dev/lumen_edid/stock/edid21_freesync_3.bin" \
  && cmp -s "$R/mnt/vendor/xgimiconfig/G0000/tv/edid21_2.bin" "$R/dev/lumen_edid/stock/edid21_2.bin"'

N=$R/dev/lumen_edid/new
S=$R/dev/lumen_edid/stock
newcopy() { cp "$S/$1" "$N/$1"; }
: > "$LOG"
newcopy edid14_1.bin; poke "$N/edid14_1.bin" 100 377
check "a change in the base block is refused, nothing mounted, the log says why" '[ "$(run bind-b1)" = "bind-b1 refused" ] && nomount \
  && grep -q "bind-b1: edid14_1.bin: a change in the base block$" "$BLOG" && grep -q "bind-b1: answer refused$" "$BLOG"'
newcopy edid14_1.bin
for o in 140 141 159 160 200 256; do poke "$N/edid14_1.bin" $o 377; done
check "six changed bytes are refused" '[ "$(run bind-b2)" = "bind-b2 refused" ] && nomount && grep -q "bind-b2: edid14_1.bin: 6 bytes changed$" "$BLOG"'
newcopy edid14_1.bin
for o in 140 141 159 160 256; do poke "$N/edid14_1.bin" $o 377; done
check "five changed bytes past the base block pass the gate" '[ "$(run bind-b8)" = "bind-b8 ok 1" ] && [ "$(run unbind-b9)" = "unbind-b9 ok was" ]'
: > "$LOG"
rm -f "$N"/*; cp "$S/edid14_1.bin" "$N/edid14_9.bin"
check "a name outside the inputs is refused" '[ "$(run bind-b3)" = "bind-b3 refused" ]'
rm -f "$N"/*; edid "$N/edid14_1.bin" 384
check "another size is refused" '[ "$(run bind-b4)" = "bind-b4 refused" ] && grep -q "bind-b4: edid14_1.bin: not the stock size$" "$BLOG"'
rm -f "$N"/*; cp "$TV/hdcp_key.bin" "$N/hdcp_key.bin"
check "a non EDID file is refused" '[ "$(run bind-b5)" = "bind-b5 refused" ]'
cp "$TV/hdcp_key.bin" "$S/hdcp_key.bin"   # even with a stock copy of that name (a tampered stock folder)
check "a non EDID name is refused even with a stock copy" '[ "$(run bind-b7)" = "bind-b7 refused" ] && nomount'
rm -f "$S/hdcp_key.bin"
rm -f "$N"/*
check "an empty inbox is refused" '[ "$(run bind-b6)" = "bind-b6 refused" ] && nomount'

for f in edid14_1.bin edid21_2.bin edid21_freesync_3.bin; do
  newcopy $f; poke "$N/$f" 140 015; poke "$N/$f" 159 017; poke "$N/$f" 256 001
done
: > "$W/fail_tmpfs"
check "a tmpfs that cannot be mounted: failed, nothing left, the kernel words in the log" '[ "$(run bind-k1)" = "bind-k1 failed" ] \
  && ! grep -q "^mount -o bind" "$LOG" && [ ! -s "$R/dev/lumen_edid/bound.txt" ] \
  && grep -q "bind-k1: tmpfs mount on $R/mnt/lumen_edid failed$" "$BLOG" && grep -q "No space left on device" "$BLOG"'
rm -f "$W/fail_tmpfs"
: > "$LOG"
REAL2=$(readlink -f "$TV/edid21_2.bin")
check "bind: the copies from a read-only tmpfs over the real vendor paths" '[ "$(run bind-c1)" = "bind-c1 ok 3" ] \
  && grep -qx "mount -t tmpfs -o mode=0755,size=4m,nr_inodes=64 lumen_edid $R/mnt/lumen_edid" "$LOG" \
  && grep -qx "mount -o remount,ro $R/mnt/lumen_edid" "$LOG" \
  && grep -qx "mount -o bind,ro $R/mnt/lumen_edid/edid14_1.bin $(readlink -f "$TV/edid14_1.bin")" "$LOG" \
  && grep -qx "mount -o bind,ro $R/mnt/lumen_edid/edid21_2.bin $REAL2" "$LOG" \
  && [ "$(grep -c "^mount -o bind,ro" "$LOG")" -eq 3 ] \
  && cmp -s "$N/edid21_2.bin" "$R/mnt/lumen_edid/edid21_2.bin" \
  && [ "$(wc -l < "$R/dev/lumen_edid/bound.txt")" -eq 3 ]'
check "the tmpfs is mounted before any bind and made read-only first" '[ "$(grep -n "" "$LOG" | grep "tmpfs" | cut -d: -f1)" -lt "$(grep -n "remount,ro" "$LOG" | cut -d: -f1)" ] \
  && [ "$(grep -n "remount,ro" "$LOG" | cut -d: -f1)" -lt "$(grep -n "bind,ro" "$LOG" | head -1 | cut -d: -f1)" ]'
check "the tmpfs holds 32 copies of one 64 KiB page each" 'tmpfs_holds_32'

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
: > "$W/fail_bind"
: > "$LOG"
REAL1=$(readlink -f "$TV/edid14_1.bin")
check "a bind that fails takes every earlier bind and the tmpfs away, the log says which and why" '[ "$(run bind-q1)" = "bind-q1 failed" ] \
  && grep -qx "mount -o bind,ro $R/mnt/lumen_edid/edid14_1.bin $REAL1" "$LOG" && grep -qx "umount -l $REAL1" "$LOG" \
  && grep -qx "umount -l $R/mnt/lumen_edid" "$LOG" && ! grep -q lumen_edid "$R/proc/mounts" \
  && [ ! -e "$R/dev/lumen_edid/bound.txt" ] && grep -q "bind-q1: bind of edid21_2.bin over $REAL2 failed$" "$BLOG" \
  && grep -q "Permission denied" "$BLOG"'
rm -f "$W/fail_bind"
printf 'unbind-h2' > "$W/next"
check "a request that comes while the script runs is served before it exits" '[ "$(run unbind-h1)" = "unbind-h2 ok" ] \
  && grep -q "unbind-h1: answer ok$" "$BLOG" && grep -q "unbind-h2: answer ok$" "$BLOG"'
check "after unbind stock is copied again" '[ "$(run stock-g1)" = "stock-g1 ok 3" ]'
rm -rf "$TV"
check "no tv folder: none" '[ "$(run stock-g2)" = "stock-g2 none" ]'

# a big unit's folder: 8 EDID files per input of three, and edid21_4 (25 files, as on the units of a user report)
TV=$R/mnt/vendor/xgimiconfig/G0111/tv
mkdir -p "$TV"
edid "$W/e256" 256
edid "$W/e384" 384
for p in 1 2 3; do
  for n in edid14 edid20 edid20_non_hrr edid20_120hz edid21 edid21_120hz; do cp "$W/e256" "$TV/${n}_$p.bin"; done
  for n in edid21_freesync edid21_freesync_120hz; do cp "$W/e384" "$TV/${n}_$p.bin"; done
done
cp "$W/e256" "$TV/edid21_4.bin"
printf 'G0111' > "$MODEL"
rm -f "$N"/*
check "the 25 stock files of an X50 Ultra" '[ "$(run stock-m1)" = "stock-m1 ok 25" ]'
for f in "$S"/*; do b=${f##*/}; newcopy "$b"; poke "$N/$b" 140 015; poke "$N/$b" 159 017; poke "$N/$b" 256 001; done
: > "$LOG"
check "all 25 copies are bound" '[ "$(run bind-m2)" = "bind-m2 ok 25" ] && [ "$(grep -c "^mount -o bind,ro" "$LOG")" -eq 25 ] \
  && tmpfs_holds_32 && [ "$(wc -l < "$R/dev/lumen_edid/bound.txt")" -eq 25 ]'
check "unbind of the 25" '[ "$(run unbind-m3)" = "unbind-m3 ok was" ]'

# more files than Lumen Core ever binds (HdmiAudioCap.MAX_FILES = 32): refused before anything is mounted
TV=$R/mnt/vendor/xgimiconfig/G0100/tv
mkdir -p "$TV"
k=1
while [ "$k" -le 33 ]; do cp "$W/e256" "$TV/edid$k""_1.bin"; k=$((k + 1)); done
printf 'G0100' > "$MODEL"
rm -f "$N"/*
check "33 stock files are copied" '[ "$(run stock-n1)" = "stock-n1 ok 33" ]'
for f in "$S"/*; do b=${f##*/}; newcopy "$b"; poke "$N/$b" 140 015; done
: > "$LOG"
check "33 copies are refused, nothing mounted" '[ "$(run bind-n2)" = "bind-n2 refused" ] && nomount && grep -q "bind-n2: more than 32 files$" "$BLOG"'
rm -f "$N/edid33_1.bin"
check "32 copies are bound" '[ "$(run bind-n3)" = "bind-n3 ok 32" ] && [ "$(run unbind-n4)" = "unbind-n4 ok was" ]'

# the log stays small: past LOG_MAX it keeps its newer half
awk 'BEGIN { for (i = 0; i < 800; i++) print "12-13 05:00:00 old-" i ": a line of an earlier request" }' >> "$BLOG"
check "the log is cut to its newer half past 32 KiB" '[ "$(wc -c < "$BLOG")" -gt 32768 ] && [ "$(run unbind-p1)" = "unbind-p1 ok" ] \
  && [ "$(wc -c < "$BLOG")" -le 16600 ] && grep -q "unbind-p1: answer ok$" "$BLOG" && ! grep -q "old-1: " "$BLOG"'

# ---- the Dolby Vision target files (dv verbs): a TITAN's HDR.ini names three user files, the vendor wrote two of them
check "dv: a model without the HDR.ini: none" '[ "$(run dvstock-v0)" = "dvstock-v0 none" ]'
DM=H0063
printf "$DM" > "$MODEL"
VX=$R/mnt/vendor/xgimiconfig/$DM
mkdir -p "$VX/HDR" "$VX/HDR_BIN"
cat > "$VX/HDR/HDR.ini" <<EOF
[dolby_level]
dolby_3d_lut0 = "/mnt/vendor/xgimiconfig/$DM/HDR_BIN/dolby_01.bin"
dolby_factory = "/mnt/vendor/xgimiconfig/$DM/HDR_BIN/dolby_factory_01.cfg"
dolby_user = "/mnt/vendor/xgimiconfig/$DM/HDR_BIN/dolby_user_01.txt"
fluorescence_dolby_user = "/mnt/vendor/xgimiconfig/$DM/HDR_BIN/dolby_user_02.txt"
five_dolby_user = "/mnt/vendor/xgimiconfig/$DM/HDR_BIN/dolby_user_03.txt"
other_dolby_user = "/data/dolby_user_04.txt"
EOF
mkdir -p "$R/data"
echo "a user file outside the vendor folder" > "$R/data/dolby_user_04.txt"
dvuser() {   # dvuser FILE TMAX TMIN: a user file the way the vendor writes it
  : > "$1"
  for s in "[Global]" "[PictureMode = 0]" "[PictureMode = 1]" "[PictureMode = 2]"; do
    printf '%s\nTmax = %s\nTmin = %s\nTgamma = 2.200\nTPrimaries = 0.72240 0.27510 0.12610 0.81400 0.13870 0.03770 0.31270 0.32900\n\n' "$s" "$2" "$3" >> "$1"
  done
}
dvuser "$VX/HDR_BIN/dolby_user_01.txt" 307.5000 0.1000
dvuser "$VX/HDR_BIN/dolby_user_02.txt" 380.7000 0.1000
echo factory > "$VX/HDR_BIN/dolby_factory_01.cfg"
cp "$VX/HDR_BIN/dolby_user_01.txt" "$W/real01"
cp "$VX/HDR_BIN/dolby_user_02.txt" "$W/real02"
DVD=$R/dev/lumen_edid/dv
DVM=$R/mnt/lumen_dv
DN=$DVD/new
mkdir -p "$VX/tv"                                   # the EDID folder of this model (an EDID unbind below)
check "dv: no layer, dvstate says 0" '[ "$(run dvstate-v1)" = "dvstate-v1 ok 0" ]'
check "dv: dvsnap without a layer is refused" '[ "$(run dvsnap-v2)" = "dvsnap-v2 refused" ]'
: > "$LOG"
check "dv: dvopen before dvstock is refused, nothing mounted" '[ "$(run dvopen-v3)" = "dvopen-v3 refused" ] && nomount'
check "dv: dvstock copies the two user files that exist, nothing else" '[ "$(run dvstock-v4)" = "dvstock-v4 ok 2" ] \
  && [ "$(ls "$DVD/stock" | tr "\n" " ")" = "dolby_user_01.txt dolby_user_02.txt " ] \
  && cmp -s "$DVD/stock/dolby_user_01.txt" "$W/real01" && [ "$(ls -l "$DVD/stock/dolby_user_02.txt" | cut -c1-10)" = "-rw-r-----" ]'
: > "$W/fail_tmpfs"
: > "$LOG"
check "dv: a tmpfs that cannot be mounted: failed, no layer" '[ "$(run dvopen-v5)" = "dvopen-v5 failed" ] && [ ! -s "$DVD/layer.txt" ] \
  && ! grep -q "^mount -o bind" "$LOG" && [ "$(run dvstate-v6)" = "dvstate-v6 ok 0" ]'
rm -f "$W/fail_tmpfs"
: > "$LOG"
check "dv: dvopen puts ONE writable tmpfs over both files, plain binds" '[ "$(run dvopen-v7)" = "dvopen-v7 ok 2" ] \
  && grep -qx "mount -t tmpfs -o mode=0755,size=512k,nr_inodes=16 lumen_dv $DVM" "$LOG" \
  && grep -qx "mount -o bind $DVM/dolby_user_01.txt $(readlink -f "$VX/HDR_BIN/dolby_user_01.txt")" "$LOG" \
  && [ "$(grep -c "^mount -o bind" "$LOG")" -eq 2 ] && ! grep -q "remount,ro" "$LOG" \
  && cmp -s "$DVM/dolby_user_02.txt" "$W/real02" && [ "$(wc -l < "$DVD/layer.txt")" -eq 2 ] \
  && [ "$(run dvstate-v8)" = "dvstate-v8 ok 2 rw" ]'
dvuser "$DVM/dolby_user_01.txt" 169.2000 0.1000     # the vendor writes another DV screen size into the layer
check "dv: dvsnap copies what the layer holds now, for the app group only" '[ "$(run dvsnap-v9)" = "dvsnap-v9 ok 2" ] \
  && cmp -s "$DVD/top/dolby_user_01.txt" "$DVM/dolby_user_01.txt" && [ "$(ls -l "$DVD/top/dolby_user_01.txt" | cut -c1-10)" = "-rw-r-----" ]'
sealed() {   # sealed FILE TMAX TMIN
  dvuser "$W/want" "$2" "$3"
  cmp -s "$1" "$W/want"
}
seal_try() {   # seal_try REQ: the answer of dvseal with what is in new/, the layer unchanged when refused
  cp "$DVM/dolby_user_01.txt" "$W/before01"
  : > "$LOG"
  a=$(run "$1")
  [ "$a" = "$1 refused" ] && cmp -s "$DVM/dolby_user_01.txt" "$W/before01" && ! grep -q "remount" "$LOG"
}
rm -f "$DN"/*
dvuser "$DN/dolby_user_01.txt" 999.0000 0.0050
check "dv: a seal that changes Tmax is refused, the layer unchanged" 'seal_try dvseal-w1'
dvuser "$DN/dolby_user_01.txt" 169.2000 0.0000
check "dv: a Tmin of 0 is refused" 'seal_try dvseal-w2'
dvuser "$DN/dolby_user_01.txt" 169.2000 1.0000
check "dv: a Tmin of 1 nit is refused" 'seal_try dvseal-w3'
dvuser "$DN/dolby_user_01.txt" 169.2000 0.005
check "dv: another length is refused" 'seal_try dvseal-w4'
dvuser "$DN/dolby_user_01.txt" 169.2000 0.0050
printf 'x' | dd of="$DN/dolby_user_01.txt" bs=1 seek=$(($(wc -c < "$DN/dolby_user_01.txt") - 1)) count=1 conv=notrunc 2>/dev/null
check "dv: a copy without the final newline is refused" 'seal_try dvseal-w5'
rm -f "$DN"/*
dvuser "$DVM/dolby_user_02.txt" 1.0000 0.1000      # a line of the Tmin shape that is not a Tmin line
sed 's/^Tmax = 1.0000$/Tmin = 0.0050/' "$DVM/dolby_user_02.txt" > "$DN/dolby_user_02.txt"
check "dv: another line turned into a Tmin line is refused" 'seal_try dvseal-w5b'
cp "$W/real02" "$DVM/dolby_user_02.txt"
rm -f "$DN"/*
dvuser "$DN/dolby_user_03.txt" 169.2000 0.0050
check "dv: a user file the layer does not hold is refused" 'seal_try dvseal-w6 && grep -q "not under the layer: dolby_user_03.txt" "$BLOG"'
rm -f "$DN"/*
cp "$VX/HDR_BIN/dolby_factory_01.cfg" "$DN/dolby_factory_01.cfg"
check "dv: a name that is not a user file is refused" 'seal_try dvseal-w7'
rm -f "$DN"/*
check "dv: an empty inbox is refused" 'seal_try dvseal-w8'
dvuser "$DN/dolby_user_01.txt" 169.2000 0.0050
dvuser "$DN/dolby_user_02.txt" 380.7000 0.0050
: > "$LOG"
check "dv: the seal writes the copies into the layer and makes it read-only" '[ "$(run dvseal-w9)" = "dvseal-w9 ok 2" ] \
  && sealed "$DVM/dolby_user_01.txt" 169.2000 0.0050 && sealed "$DVM/dolby_user_02.txt" 380.7000 0.0050 \
  && [ "$(grep -n "remount,rw $DVM" "$LOG" | cut -d: -f1)" -lt "$(grep -n "remount,ro $DVM" "$LOG" | cut -d: -f1)" ] \
  && [ "$(run dvstate-w10)" = "dvstate-w10 ok 2 ro" ]'
dvuser "$DN/dolby_user_01.txt" 169.2000 0.1000
dvuser "$DN/dolby_user_02.txt" 380.7000 0.1000
check "dv: the stock floor goes back the same way" '[ "$(run dvseal-w11)" = "dvseal-w11 ok 2" ] && sealed "$DVM/dolby_user_02.txt" 380.7000 0.1000'
: > "$LOG"
check "dv: a second dvopen keeps the layer and makes it writable again" '[ "$(run dvopen-w12)" = "dvopen-w12 ok 2" ] \
  && grep -qx "mount -o remount,rw $DVM" "$LOG" && ! grep -q "tmpfs\|bind" "$LOG" && [ "$(run dvstate-w13)" = "dvstate-w13 ok 2 rw" ]'
dvuser "$VX/HDR_BIN/dolby_user_01.txt" 100.0000 0.2000
check "dv: dvstock while the layer is up keeps the copies of before it" '[ "$(run dvstock-w14)" = "dvstock-w14 ok 2" ] \
  && cmp -s "$DVD/stock/dolby_user_01.txt" "$W/real01"'
cp "$W/real01" "$VX/HDR_BIN/dolby_user_01.txt"
: > "$LOG"
check "dv: an EDID unbind leaves the Dolby Vision layer alone" '[ "$(run unbind-w15)" = "unbind-w15 ok" ] && ! grep -q "lumen_dv" "$LOG" \
  && grep -q " $DVM tmpfs" "$R/proc/mounts"'
check "dv: the real vendor files were never written" 'cmp -s "$VX/HDR_BIN/dolby_user_01.txt" "$W/real01" && cmp -s "$VX/HDR_BIN/dolby_user_02.txt" "$W/real02"'
check "dv: the script never writes a real Dolby Vision path, never unbinds the layer" '! grep -nE "^[^#]*> *\"?\\\$t\"?( |$)" "$SCRIPT" \
  && ! grep -nE "^[^#]*umount[^#]*(DVLIST|dolby)" "$SCRIPT"'
printf no > "$CAP"
check "dv: a model without the bridge is refused" '[ "$(run dvstock-w16)" = "dvstock-w16 refused" ]'

check "rc: root oneshot on the request prop after boot, the inbox for the system uid" 'grep -qx "service lumen_edid /system/bin/sh /system/etc/lumen/lumen_edid.sh" "$RC" \
  && grep -qx "on property:sys.lumen.edid.req=\* && property:sys.boot_completed=1" "$RC" \
  && grep -qx "    mkdir /dev/lumen_edid 0770 root system" "$RC" \
  && grep -qx "    mkdir /dev/lumen_edid/new 0770 system system" "$RC" \
  && grep -qx "    seclabel u:r:su:s0" "$RC" && grep -qx "    oneshot" "$RC" && grep -qx "    disabled" "$RC"'
check "the script writes no vendor file and calls no vendor tool" '! grep -nE "^[^#]*(> *\"?\\\$TV|dd |/vendor/bin|service call|cmd )" "$SCRIPT"'
check "the problem report carries the log this script writes" 'grep -qx "LOG=\$D/log.txt" "$SCRIPT" && grep -qx "D=\$R/dev/lumen_edid" "$SCRIPT" \
  && grep -qF "{\"helpers/lumen_edid.txt\", \"/dev/lumen_edid/log.txt\"}" "$G/apps/core/lumen-report/src/org/lumen/report/ReportCollector.java"'

echo "edid_bridge_test: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
