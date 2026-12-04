#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# fwsim.sh: the shared firmware copy (vendors/xgimi/modules/lumen-fwcopy) on real XGIMI partition images, on a computer.
#
#   bash vendors/xgimi/modules/lumen-fwcopy/test/fwsim.sh DUMP OTA_IMG [WORK]
#
#   DUMP     a stock dump with name_a.img and name_b.img of every partition of the XGIMI set (X50 G0111 v1.2.64,
#            running half a, from ro.boot.slot_suffix of its cmdline), rom_emmc_boot_a/_b the two eMMC boot areas, and
#            DUMP/vendor/bin/{rom_emmc_boot.bin,postinst_mtk}: the running vendor's files (official v1.2.64 vendor,
#            a394f109 and 303152c9), DUMP/other_stage/rom_emmc_boot.bin: another first stage (official v1.3.38, 1d8b40e5)
#   OTA_IMG  the partition images of an older XGIMI update of the same build line (H0062 v1.2.54 payload, extracted)
#   WORK     scratch dir (default $TMPDIR/fwsim), about 1.5 GB, removed at the end
#   VENDOR   default DUMP/vendor; EXTCSD the kernel's EXT_CSD text, default: written here with [179] = 0x08 (boot area 1,
#            the area of the dump's running half a; no live X50 read exists, the HB read gave the format)
#
# The case of the owner's question (2026-11-15): XGIMI's own update left the other half on another version, so the two
# halves differ in the boot chain too (boot, dtbo, mboot, tvconfig, tvservice, bootdata) and not only in optee, owl,
# satf, xgimiconfig, vbmeta_system. The script writes the old images over half b of a copy of the dump (as
# update_engine does: the image bytes, the rest of the partition as it was), then:
#   0. the first stage: the running area is the running vendor's file outside the mt5877 ranges of PostWrite, and so
#      is the other area of this dump (both first stages are v1.2.64);
#   1. plan: every set partition that differs is planned, nothing else; the first stage same, from the vendor's file;
#   2. dry run: every source read twice, nothing written (every file the same sha256 as before), force_ro untouched;
#   3. real run with the power going off in the middle: stopped, half b unbootable, fenced parts seen by a new plan
#      made from the bytes alone (the journal removed);
#   4. the run again: the set the same in both halves, verifyEqual clean;
#   5. a third run: nothing to copy (idempotent);
#   6. the running half, vbmeta_a/_b, rom_emmc_boot (both areas: the first stage was the same), misc: byte for byte;
#   7. another first stage in area b (the v1.3.38 file at 0, as XGIMI's post-install step writes it): planned after the
#      set, written from the running vendor's file (power cut inside it, then again), the two areas then differ only
#      inside the projector's own ranges, past the file as before, force_ro 1 again, the running area untouched.
# Exit 0 only when every step holds. Host only, never a projector.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
MOD=$(cd "$HERE/.." && pwd)
DUMP=${1:?usage: fwsim.sh DUMP OTA_IMG [WORK]}
OTA=${2:?usage: fwsim.sh DUMP OTA_IMG [WORK]}
W=${3:-${TMPDIR:-/tmp}/fwsim}
JH=${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}
VENDOR=${VENDOR:-$DUMP/vendor}
SET="boot bootdata dtbo mboot optee owl satf tvconfig tvservice vbmeta_system xgimiconfig"
STAGE=rom_emmc_boot
OTHER="vbmeta $STAGE"
FILE=$VENDOR/bin/rom_emmc_boot.bin
OTHER_FILE=$DUMP/other_stage/rom_emmc_boot.bin
FAILS=0
ok() { echo "ok   $1"; }
bad() { echo "FAIL $1"; FAILS=$((FAILS + 1)); }
sim() { "$JH/bin/java" -cp "$W/cls" org.lumen.fwcopy.FwSim "$W/dev" G0111 _a "$@"; }
shas() { (cd "$W/dev" && sha256sum *.img | sort -k2); }
# byte ranges where an area differs from a file (inside the file's length) and whether it is zero after it
ranges() {
  python3 - "$1" "$2" <<'EOF'
import sys
f = open(sys.argv[1], 'rb').read(); a = open(sys.argv[2], 'rb').read()
r = []; i = 0
while i < len(f):
    if f[i] != a[i]:
        j = i
        while j < len(f) and f[j] != a[j]: j += 1
        if r and i - r[-1][1] <= 16: r[-1] = (r[-1][0], j - 1)
        else: r.append((i, j - 1))
        i = j
    else: i += 1
print(' '.join('%x-%x' % x for x in r) or 'none', '| zero after the file:', a[len(f):].count(0) == len(a) - len(f))
EOF
}
# every range inside the projector's own ranges (PostWrite.MT5877_FIRST_STAGE: 0x66c00-0x67000, 0x9a400-0x9a800)
inside() {
  local r s e
  for r in $1; do
    [ "$r" = none ] && continue
    s=$((16#${r%-*})); e=$((16#${r#*-}))
    { [ $s -ge $((0x66c00)) ] && [ $e -lt $((0x67000)) ]; } || { [ $s -ge $((0x9a400)) ] && [ $e -lt $((0x9a800)) ]; } || return 1
  done
}
# the dump's halves with XGIMI's older update in half b: its image bytes, the rest of each partition as the dump had it
fresh() {
  rm -rf "$W/dev" && mkdir -p "$W/dev/vendor/bin" || exit 1
  for n in $SET $OTHER; do cp "$DUMP/${n}_a.img" "$DUMP/${n}_b.img" "$W/dev/" || exit 1; done
  cp "$DUMP/misc.img" "$W/dev/misc.img" && cp "$FILE" "$VENDOR/bin/postinst_mtk" "$W/dev/vendor/bin/" || exit 1
  if [ -n "${EXTCSD:-}" ]; then cp "$EXTCSD" "$W/dev/ext_csd.txt" || exit 1
  else python3 -c 'import sys; e = bytearray(512); e[179] = 0x08; open(sys.argv[1], "w").write(e.hex() + "\n")' "$W/dev/ext_csd.txt"; fi
  for n in $SET; do
    [ -f "$OTA/$n.img" ] || { bad "no $n.img in $OTA"; continue; }
    [ "$(stat -c %s "$OTA/$n.img")" -le "$(stat -c %s "$W/dev/${n}_b.img")" ] || { bad "$n.img is larger than ${n}_b"; continue; }
    dd if="$OTA/$n.img" of="$W/dev/${n}_b.img" conv=notrunc status=none
  done
}

rm -rf "$W" && mkdir -p "$W/cls" || exit 1
trap 'rm -rf "$W"' EXIT
"$JH/bin/javac" -nowarn -encoding UTF-8 -d "$W/cls" "$MOD"/src/org/lumen/fwcopy/*.java "$HERE/FwSim.java" || exit 1
grep -q "slot_suffix=_a" "$DUMP/cmdline.txt" && ok "the dump ran from half a" || bad "the dump is not from half a"
[ -f "$FILE" ] && [ -f "$VENDOR/bin/postinst_mtk" ] && [ -f "$OTHER_FILE" ] || { echo "FAIL no $FILE, postinst_mtk or $OTHER_FILE"; exit 1; }
L=$(stat -c %s "$FILE")
fresh
echo "--- the halves now (sha256 a / b)"
for n in $SET; do
  a=$(sha256sum < "$W/dev/${n}_a.img" | cut -c1-16); b=$(sha256sum < "$W/dev/${n}_b.img" | cut -c1-16)
  printf '  %-14s %10s  %s  %s  %s\n' "$n" "$(stat -c %s "$W/dev/${n}_a.img")" "$a" "$b" "$([ "$a" = "$b" ] && echo same || echo differs)"
done
echo "=== 0. the first stage: the running vendor's file ($L bytes, sha256 $(sha256sum < "$FILE" | cut -c1-16)) against both areas"
RUN_R=$(ranges "$FILE" "$W/dev/${STAGE}_a.img"); OTH_R=$(ranges "$FILE" "$W/dev/${STAGE}_b.img")
echo "  running area ${STAGE}_a differs at: $RUN_R"
echo "  other area   ${STAGE}_b differs at: $OTH_R"
inside "${RUN_R%% |*}" && [ "${RUN_R##*: }" = True ] && ok "the running area is the running vendor's file outside the projector's own ranges, zero after it" \
  || bad "the running area is not the running vendor's file: $RUN_R"
inside "${OTH_R%% |*}" && ok "the other area holds the same first stage (both v1.2.64 in this dump)" || bad "the other area: $OTH_R"
shas > "$W/before.txt"

echo "=== 1. plan"
sim plan > "$W/plan.txt"; rc=$?
cat "$W/plan.txt"
[ $rc = 0 ] && ! grep -q REFUSED "$W/plan.txt" && ok "the plan is not refused" || bad "the plan was refused (rc $rc)"
want=$(for n in $SET; do cmp -s "$W/dev/${n}_a.img" "$W/dev/${n}_b.img" || echo "$n"; done | paste -sd, | sed 's/,/, /g')
grep -qF "copy: [$want]," "$W/plan.txt" && ok "every differing set partition planned: $want" || bad "planned $(grep '^copy:' "$W/plan.txt"), want [$want]"
grep -q "vbmeta LEFT_OUT" "$W/plan.txt" && ok "vbmeta left out" || bad "vbmeta not left out"
grep -qF "  $STAGE COPY (XGIMI's update writes it from the new vendor's post-install step)" "$W/plan.txt" && ok "the first stage is in the set as the post-install write" \
  || bad "the first stage line: $(grep "^  $STAGE " "$W/plan.txt")"
grep -qP "^  FW\t$STAGE\tsame\t$L\t/vendor/bin/rom_emmc_boot.bin=" "$W/plan.txt" && ok "the first stage: same, judged against the running vendor's file" || bad "the first stage FW line: $(grep -P "^  FW\t$STAGE" "$W/plan.txt")"

echo "=== 2. dry run"
sim dry > "$W/dry.txt"; rc=$?
grep -E "^result|WOULD: mark|second|read twice" "$W/dry.txt" | head -5
[ $rc = 0 ] && grep -q "0 bytes written" "$W/dry.txt" && ok "dry run: verified, 0 bytes written" || bad "dry run rc $rc"
shas | diff -q - "$W/before.txt" > /dev/null && ok "dry run: every file as before" || bad "dry run changed a file"
[ ! -f "$W/dev/fwcopy.state" ] && [ ! -f "$W/dev/halves.txt" ] && ! ls "$W/dev"/force_ro_* > /dev/null 2>&1 \
  && ok "dry run: no journal, no boot record write, force_ro never touched" || bad "dry run wrote the journal, the boot record or force_ro"

echo "=== 3. real run, the power goes off after 300 MiB"
sim real $((300 << 20)) > "$W/cut.txt"; rc=$?
grep -E "^result|^halves|STOP|copied and read back" "$W/cut.txt"
[ $rc = 2 ] && grep -q "power off" "$W/cut.txt" && ok "stopped by the power cut" || bad "the cut run rc $rc"
grep -q "_b=unbootable" "$W/cut.txt" && ok "half b unbootable" || bad "half b not unbootable"
mv "$W/dev/fwcopy.state" "$W/cut.state"   # the journal lost too: the bytes alone must tell
sim plan > "$W/replan.txt"
grep "^copy:" "$W/replan.txt"
grep -qE "unfinished in half b: \[.+\]" "$W/replan.txt" && ok "a new plan from the bytes alone sees the unfinished parts" || bad "no unfinished part seen"
grep -E "^  FW" "$W/replan.txt" | grep -q "unfinished" && ok "the plan lines name them" || bad "no unfinished line"

echo "=== 4. the run again"
sim real > "$W/again.txt"; rc=$?
grep -E "^result|copied and read back" "$W/again.txt"
[ $rc = 0 ] && ok "verified" || bad "the second run rc $rc"
sim verify > "$W/verify.txt"; rc=$?
tail -1 "$W/verify.txt"
[ $rc = 0 ] && ok "verifyEqual: the set the same in both halves" || bad "verifyEqual rc $rc"
for n in $SET; do cmp -s "$W/dev/${n}_a.img" "$W/dev/${n}_b.img" || bad "${n}_b differs from ${n}_a"; done

echo "=== 5. a third run"
sim real > "$W/third.txt"; rc=$?
grep -q "nothing to copy" "$W/third.txt" && grep -q "0 bytes written" "$W/third.txt" && [ $rc = 0 ] && ok "nothing to copy, nothing written" || bad "the third run rc $rc"

echo "=== 6. what is never written"
shas > "$W/after.txt"
for f in $(for n in $SET $OTHER; do echo "${n}_a.img"; done) vbmeta_b.img rom_emmc_boot_b.img misc.img; do
  [ "$(grep " $f\$" "$W/before.txt")" = "$(grep " $f\$" "$W/after.txt")" ] || bad "$f changed"
done
ok "the running half, vbmeta_a/_b, rom_emmc_boot_a/_b, misc: checked byte for byte"

echo "=== 7. another first stage in area b: the v1.3.38 file ($(sha256sum < "$OTHER_FILE" | cut -c1-16)) at 0, as XGIMI's post-install step writes it"
fresh
dd if="$OTHER_FILE" of="$W/dev/${STAGE}_b.img" conv=notrunc status=none
cp "$W/dev/${STAGE}_b.img" "$W/stage_b_before.img"
shas > "$W/before7.txt"
sim plan > "$W/plan7.txt"; rc=$?
grep -E "^copy:|^  FW.$STAGE" "$W/plan7.txt"
[ $rc = 0 ] && ! grep -q REFUSED "$W/plan7.txt" && ok "the plan is not refused" || bad "the plan was refused (rc $rc)"
grep -qF "copy: [$want, $STAGE]," "$W/plan7.txt" && ok "the differing set and then the first stage: $want, $STAGE" || bad "planned $(grep '^copy:' "$W/plan7.txt")"
grep -qP "^  FW\t$STAGE\tcopy\t$L\t/vendor/bin/rom_emmc_boot.bin=" "$W/plan7.txt" && ok "the first stage's source is the running vendor's file" || bad "the first stage FW line"
CUT=$(( $(echo $SET | wc -w) * 4096 + 4096 + L / 2 ))
for n in $SET; do CUT=$(( CUT + $(stat -c %s "$W/dev/${n}_a.img") )); done
sim real "$CUT" > "$W/cut7.txt"; rc=$?
grep -E "^result|^halves|STOP|written and read back|force_ro" "$W/cut7.txt"
[ $rc = 2 ] && grep -q "power off" "$W/cut7.txt" && ok "stopped by the power cut inside the first stage" || bad "the cut run rc $rc"
grep -q "_b=unbootable" "$W/cut7.txt" && ok "half b unbootable" || bad "half b not unbootable"
rm -f "$W/dev/fwcopy.state" "$W/dev"/force_ro_*   # the journal lost, the projector started again: the bytes alone must tell
sim real > "$W/again7.txt"; rc=$?
grep -E "^result|written and read back|force_ro" "$W/again7.txt"
[ $rc = 0 ] && ok "the run again: verified" || bad "the second run rc $rc"
sim verify > "$W/verify7.txt"; rc=$?
[ $rc = 0 ] && ok "verifyEqual: the set the same in both halves, the first stage the running file" || bad "verifyEqual rc $rc"
cmp -s -n "$L" "$FILE" "$W/dev/${STAGE}_b.img" && ok "${STAGE}_b holds the running vendor's file byte for byte" || bad "${STAGE}_b is not the running vendor's file"
cmp -s <(tail -c +$((L + 1)) "$W/dev/${STAGE}_b.img") <(tail -c +$((L + 1)) "$W/stage_b_before.img") && ok "${STAGE}_b past the file as before" || bad "${STAGE}_b changed past the file"
NOW_R=$(ranges "$W/dev/${STAGE}_b.img" "$W/dev/${STAGE}_a.img")
inside "${NOW_R%% |*}" && ok "the two areas now differ only inside the projector's own ranges: ${NOW_R%% |*}" || bad "the areas differ outside the ranges: $NOW_R"
for n in mmcblk0boot0 mmcblk0boot1; do
  [ ! -f "$W/dev/force_ro_$n" ] || [ "$(cat "$W/dev/force_ro_$n")" = 1 ] || bad "force_ro of $n is $(cat "$W/dev/force_ro_$n")"
done
ok "force_ro of both areas 1 (or never touched)"
sim real > "$W/third7.txt"; rc=$?
grep -q "nothing to copy" "$W/third7.txt" && grep -q "0 bytes written" "$W/third7.txt" && [ $rc = 0 ] && ok "a third run: nothing to copy, nothing written" || bad "the third run rc $rc"
shas > "$W/after7.txt"
for f in $(for n in $SET $OTHER; do echo "${n}_a.img"; done) vbmeta_b.img misc.img; do
  [ "$(grep " $f\$" "$W/before7.txt")" = "$(grep " $f\$" "$W/after7.txt")" ] || bad "$f changed"
done
ok "the running half (its first stage too), vbmeta_a/_b, misc: checked byte for byte"
echo "fwsim: $FAILS failed"
[ $FAILS = 0 ]
