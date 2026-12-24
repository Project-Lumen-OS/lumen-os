#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# hb_revisions_mutate.sh: mutation check of the gates of the Z9X HB by model and stock firmware: G0130 on V6.16.24 and
# V6.17.12, G0148 and G0118 on V6.17.12 only. Each mutant below breaks one gate in a scratch copy of the tree (symlinks to the tree, the mutated file's folders copied);
# the suite named with it must turn red, and the unmutated copy must pass every suite used.
#   bash tools/devices/test/hb_revisions_mutate.sh             every mutant
#   MUT_ONLY='gmpf_ f4_' bash tools/devices/test/hb_revisions_mutate.sh    only mutants whose name starts so
#   MUT_SKIP_SUITES='dsu inst' bash tools/devices/test/hb_revisions_mutate.sh  leave out every mutant judged by those
#   suites and their unmutated check (said at the end)
# Suites: tostock = the hb_tostock cases of tools/devices/test/lumen_ota_test.sh (under sh), hooks =
# apps/live-installer/test/hooks_tests.sh, hash = tools/devices/test/hb_gmpf_hash_test.sh, features = vendors/xgimi/hal/aidl-gmpf/test/features/run.sh,
# dsu = apps/live-installer/test/run.sh, index = tools/devices/test/installer_catalog_test.py, aidl = check_aidl_hal_test.sh,
# info = support/apps/LumenInfo/test/run.sh, parity = tools/devices/test/installer_ps1_parity.py, inst =
# tools/devices/test/installer_hb.sh (slow, about 10 minutes a run), ps1 = tools/devices/test/installer_ps1_hb.sh (slow,
# needs PowerShell). The tree is only read: installer/lib and installer/certs are whole
# copies in the scratch tree (the installer tests write their test allow-lists and certificate into their copy of it).
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/hb_mut.XXXXXX")
trap 'rm -rf "$W"' EXIT
PASS=0 FAIL=0

suite() {  # name -> the command, run in the scratch tree T
  case "$1" in
    hash) echo 'bash tools/devices/test/hb_gmpf_hash_test.sh' ;;
    features) echo 'LUMEN_GSI=$PWD sh vendors/xgimi/hal/aidl-gmpf/test/features/run.sh' ;;  # the model rows of T
    dsu) echo 'sh apps/live-installer/test/run.sh' ;;
    index) echo 'python3 -B tools/devices/test/installer_catalog_test.py' ;;
    aidl) echo 'bash tools/devices/test/check_aidl_hal_test.sh' ;;
    info) echo 'sh support/apps/LumenInfo/test/run.sh' ;;
    inst) echo 'bash tools/devices/test/installer_hb.sh' ;;
    parity) echo 'python3 tools/devices/test/installer_ps1_parity.py' ;;
    ps1) echo 'bash tools/devices/test/installer_ps1_hb.sh' ;;
    tostock) echo 'SH=sh sh tools/devices/test/lumen_ota_test.sh hb_tostock' ;;
    hooks) echo 'sh apps/live-installer/test/hooks_tests.sh' ;;
  esac
}
tree() {  # file...: a scratch tree T of symlinks to G, every folder on the way to each FILE real, each FILE a copy
  rm -rf "$W/t"; T=$W/t
  python3 -B - "$G" "$T" "$@" <<'PY'
import os, shutil, sys
g, t, rels = sys.argv[1], sys.argv[2], [r for r in sys.argv[3:] if r]
real = {""}
for r in rels:
    parts = r.split("/")
    for i in range(1, len(parts)):
        real.add("/".join(parts[:i]))
# whole copies: the installer tests 'cp -R' installer/lib into their case folder and then write their test allow-lists
# into it; a symlink there would let them write into the real tree
whole = {"installer/lib", "installer/certs"}
def fill(rel):
    src, dst = os.path.join(g, rel), os.path.join(t, rel)
    os.makedirs(dst, exist_ok=True)
    for n in os.listdir(src):
        sub = n if not rel else rel + "/" + n
        if sub in whole:
            shutil.copytree(os.path.join(src, n), os.path.join(dst, n), symlinks=False)
        elif sub in real:
            fill(sub)
        elif sub in rels:
            shutil.copy2(os.path.join(src, n), os.path.join(dst, n))
        else:
            os.symlink(os.path.join(src, n), os.path.join(dst, n))
fill("")
PY
}
edit() {  # file old new: exactly one occurrence
  python3 -B - "$T/$1" "$2" "$3" <<'PY'
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding="utf-8-sig").read()
raw = open(p, "rb").read()
if s.count(old) != 1:
    sys.exit("edit: %r found %d times" % (old, s.count(old)))
out = s.replace(old, new).encode("utf-8")
open(p, "wb").write((b"\xef\xbb\xbf" if raw.startswith(b"\xef\xbb\xbf") else b"") + out)
PY
}
want() { [ -z "${MUT_ONLY:-}" ] && return 0; local p; for p in $MUT_ONLY; do case "$1" in "$p"*) return 0 ;; esac; done; return 1; }
LEFT=0
left_out() { case " ${MUT_SKIP_SUITES:-} " in *" $1 "*) LEFT=$((LEFT + 1)); return 0 ;; esac; return 1; }
mut() {  # name suite file[:file...] old new: the same edit in each file
  want "$1" || return 0
  left_out "$2" && return 0
  local f files
  files=$(printf '%s' "$3" | tr ':' ' ')
  # shellcheck disable=SC2086
  tree $files
  for f in $files; do
    if ! edit "$f" "$4" "$5" 2> "$W/edit"; then FAIL=$((FAIL + 1)); echo "FAIL $1 (edit not applied: $(cat "$W/edit"))"; return; fi
  done
  if (cd "$T" && eval "$(suite "$2")") > "$W/out" 2>&1; then FAIL=$((FAIL + 1)); echo "FAIL $1 survived ($2)"
  else PASS=$((PASS + 1)); echo "ok   $1 ($2: $( { grep -m1 -E '^ *FAIL|FAILED|ERROR|rule [0-9]' "$W/out" || grep -m1 -E 'error' "$W/out"; } | cut -c1-100))"; fi
}
clean() {  # suite: the unmutated scratch tree passes it
  want "unmutated_$1" || return 0
  left_out "$1" && return 0
  tree ""
  if (cd "$T" && eval "$(suite "$1")") > "$W/out" 2>&1; then PASS=$((PASS + 1)); echo "ok   unmutated_$1 passes"
  else FAIL=$((FAIL + 1)); echo "FAIL unmutated_$1 is red"; tail -5 "$W/out"; fi
}
for s in hash features dsu index aidl info parity tostock hooks; do clean "$s"; done
[ -n "${MUT_ONLY:-}" ] && { clean inst; clean ps1; }

HP=vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/hal
LIH=support/apps/LumenInfo/src/org/lumen/info/hal
RULE='return V61712.equals(hash) && V61712_FIRMWARE.equals(firmware);'
# the vendor gmpf V1 hash, bound to the firmware
mut gmpf_hp_61712_any_fw hash $HP/GmpfHash.java "$RULE" 'return V61712.equals(hash);'
mut gmpf_info_61712_any_fw hash $LIH/GmpfHash.java "$RULE" 'return V61712.equals(hash);'
ALL3=$HP/GmpfHash.java:$LIH/GmpfHash.java
# the same mutant in every copy (they stay equal): only the rule itself catches it
mut gmpf_all_61712_any_fw hash $ALL3 "$RULE" 'return V61712.equals(hash);'
mut gmpf_all_61712_refused hash $ALL3 "$RULE" 'return false;'
mut gmpf_all_case_blind hash $ALL3 'V61712_FIRMWARE.equals(firmware)' 'V61712_FIRMWARE.equalsIgnoreCase(firmware)'
mut gmpf_all_any_hash hash $ALL3 'if (V61624.equals(hash)) return true;' 'if (hash != null) return true;'
mut gmpf_all_answer_61624 hash $ALL3 'return V61712.equals(accepted) ? V61712 : V61624;' 'return V61624;'
mut gmpf_hp_61712_refused hash $HP/GmpfHash.java "$RULE" 'return false;'
mut gmpf_hp_61624_only_on_61624 hash $HP/GmpfHash.java 'if (V61624.equals(hash)) return true;' 'if (V61624.equals(hash)) return !V61712_FIRMWARE.equals(firmware);'
mut gmpf_hp_case_blind hash $HP/GmpfHash.java 'V61712_FIRMWARE.equals(firmware)' 'V61712_FIRMWARE.equalsIgnoreCase(firmware)'
mut gmpf_hp_fw_pinned hash $HP/GmpfHash.java 'V61712_FIRMWARE = "v6.17.12"' 'V61712_FIRMWARE = "v6.17.13"'
mut gmpf_hp_transport_wrong_fw hash $HP/AidlWire.java 'new HashRule(GmpfHash.V61624, GmpfHash.V61712_FIRMWARE, GmpfHash.V61712)' 'new HashRule(GmpfHash.V61624, "v6.16.24", GmpfHash.V61712)'
mut gmpf_info_transport_fixed_fw hash $LIH/HbGmpf.java '!GmpfHash.accepted(h, fw)' '!GmpfHash.accepted(h, GmpfHash.V61712_FIRMWARE)'
mut gmpf_info_literal_hash hash $LIH/HbGmpf.java '!GmpfHash.accepted(h, fw)' '!(GmpfHash.accepted(h, fw) || "715affd032170b4d256c28c9bbc3c6cbaf5de492".equals(h))'
# the per-model stock feature.xml and the G0148 model rule (its row is data: devices/g0130/hal/model_features.tsv)
F=$HP/AidlFeatures.java
MF=devices/g0130/hal/model_features.tsv
mut features_g0148_keeps_all features $MF $'G0148\tBOOST CUSTOM_PICTURE_MODE COLOR_TEMP' 'G0148'
mut features_g0148_keeps_boost features $MF $'G0148\tBOOST CUSTOM_PICTURE_MODE COLOR_TEMP' $'G0148\tCUSTOM_PICTURE_MODE COLOR_TEMP'
mut features_g0118_keeps_all features $MF $'G0118\tBOOST CUSTOM_PICTURE_MODE COLOR_TEMP' 'G0118'
mut features_g0118_no_row features $MF $'G0118\tBOOST CUSTOM_PICTURE_MODE COLOR_TEMP\n' ''
mut features_g0118_as_g0130 features $MF $'G0118\tBOOST CUSTOM_PICTURE_MODE COLOR_TEMP' $'G0118\tANTI_RBE'
mut features_fixed_folder features $F 'return CONFIG_ROOT + model + "/feature/feature.xml";' 'return CONFIG_ROOT + "G0130/feature/feature.xml";'
mut features_unknown_model_keeps features $F 'return off != null ? off : MODEL_SENSITIVE;' 'return off != null ? off : new F[0];'
mut features_no_file_keeps features $F 'for (F f : MODEL_SENSITIVE) f.offByModel = true;' 'for (F f : new F[0]) f.offByModel = true;'
# the DSU installer's model x version table
R=apps/live-installer/src/org/lumen/dsuinstall/Revisions.java
mut dsu_g0148_dry dsu $R 'public static final boolean G0148_LIVE = true;' 'public static final boolean G0148_LIVE = false;'
mut dsu_g0148_61624_dry dsu $R 'row("hb", "G0148", HB + " (G0148)", "6.16.24", RevisionVerdict.REFUSE, null, null,' 'row("hb", "G0148", HB + " (G0148)", "6.16.24", RevisionVerdict.DRY, "Product_dapengfhm", "hb-v61624-a",'
mut dsu_g0148_61624_live dsu $R 'row("hb", "G0148", HB + " (G0148)", "6.16.24", RevisionVerdict.REFUSE, null, null,' 'row("hb", "G0148", HB + " (G0148)", "6.16.24", RevisionVerdict.LIVE, "Product_dapengfhm", "hb-v61624-a",'
mut dsu_g0148_any_live dsu $R 'row("hb", "G0148", HB + " (G0148)", ANY, RevisionVerdict.REFUSE, null, null,' 'row("hb", "G0148", HB + " (G0148)", ANY, RevisionVerdict.LIVE, "Product_dapengfhm", "hb-v61624-a",'
mut dsu_g0148_no_product dsu $R '"6.17.12", G0148_LIVE ? RevisionVerdict.LIVE : RevisionVerdict.DRY, "Product_dapengfhm",' '"6.17.12", G0148_LIVE ? RevisionVerdict.LIVE : RevisionVerdict.DRY, null,'
mut dsu_g0148_g0130_product dsu $R '"6.17.12", G0148_LIVE ? RevisionVerdict.LIVE : RevisionVerdict.DRY, "Product_dapengfhm",' '"6.17.12", G0148_LIVE ? RevisionVerdict.LIVE : RevisionVerdict.DRY, "Product_dapengse",'
mut dsu_g0118_61712_refused dsu $R 'row("hb", "G0118", HB_FLAGSHIP, "6.17.12", RevisionVerdict.LIVE, "Product_dapenghm", "hb-v61624-a",' 'row("hb", "G0118", HB_FLAGSHIP, "6.17.12", RevisionVerdict.REFUSE, "Product_dapenghm", null,'
mut dsu_g0118_61712_dry dsu $R 'row("hb", "G0118", HB_FLAGSHIP, "6.17.12", RevisionVerdict.LIVE,' 'row("hb", "G0118", HB_FLAGSHIP, "6.17.12", RevisionVerdict.DRY,'
mut dsu_g0118_no_product dsu $R 'row("hb", "G0118", HB_FLAGSHIP, "6.17.12", RevisionVerdict.LIVE, "Product_dapenghm",' 'row("hb", "G0118", HB_FLAGSHIP, "6.17.12", RevisionVerdict.LIVE, null,'
mut dsu_g0118_g0148_product dsu $R 'row("hb", "G0118", HB_FLAGSHIP, "6.17.12", RevisionVerdict.LIVE, "Product_dapenghm",' 'row("hb", "G0118", HB_FLAGSHIP, "6.17.12", RevisionVerdict.LIVE, "Product_dapengfhm",'
mut dsu_g0118_hb_name dsu $R 'HB_FLAGSHIP = "XGIMI Z9X Flagship (G0118)"' 'HB_FLAGSHIP = "XGIMI Z9X HB (G0118)"'
mut dsu_g0118_61624_live dsu $R 'row("hb", "G0118", HB_FLAGSHIP, "6.16.24", RevisionVerdict.REFUSE, "Product_dapengse", null,' 'row("hb", "G0118", HB_FLAGSHIP, "6.16.24", RevisionVerdict.LIVE, "Product_dapengse", "hb-v61624-a",'
mut dsu_g0118_any_live dsu $R 'row("hb", "G0118", HB_FLAGSHIP, ANY, RevisionVerdict.REFUSE, null, null,' 'row("hb", "G0118", HB_FLAGSHIP, ANY, RevisionVerdict.LIVE, "Product_dapenghm", "hb-v61624-a",'
mut dsu_g0130_61712_dry dsu $R 'row("hb", "G0130", HB, "6.17.12", RevisionVerdict.LIVE,' 'row("hb", "G0130", HB, "6.17.12", RevisionVerdict.DRY,'
mut dsu_blobs_first_from_only dsu apps/live-installer/src/org/lumen/dsuinstall/Blobs.java 'for (String[] o : l.froms) {' 'for (String[] o : l.froms.subList(0, 1)) {'
# the in-DSU install write safety (F1 to F3, F5): each guard removed
# turns the engine suite red
EN=apps/live-installer/src/org/lumen/dsuinstall/Engine.java
MI=apps/live-installer/src/org/lumen/dsuinstall/Misc.java
F2GATE='if (cur.successful != 1 || cur.priority == 0 || cur.tries == 0 || cur.verityCorrupted != 0)'
mut dsu_f2_stock_tries0_ok dsu $EN "$F2GATE" 'if (cur.successful != 1 || cur.priority == 0 || cur.verityCorrupted != 0)'
mut dsu_f2_stock_verity_ok dsu $EN "$F2GATE" 'if (cur.successful != 1 || cur.priority == 0 || cur.tries == 0)'
mut dsu_f2_switched_target_verity dsu $MI 'if (t.verityCorrupted != 0) return' 'if (false) return'
mut dsu_f2_switched_stock_tries0 dsu $MI 'if (c.tries <= 0 || c.verityCorrupted != 0) return' 'if (c.verityCorrupted != 0) return'
mut dsu_f2_switched_stock_verity dsu $MI 'if (c.tries <= 0 || c.verityCorrupted != 0) return' 'if (c.tries <= 0) return'
mut dsu_f3_priority_judges dsu $EN 'boolean bootable = ts.tries > 0 || ts.successful == 1;' 'boolean bootable = ts.priority > 0 && (ts.tries > 0 || ts.successful == 1);'
mut dsu_f1_refused_no_keep dsu $EN 'if (!back) keep = true;   // slot t may be active:' '// slot t may be active:'
mut dsu_f1_bad_switch_no_keep dsu $EN 'if (!back) keep = true;   // slot t may still be active:' '// slot t may still be active:'
mut dsu_f1_verified_no_keep dsu $EN 'keep = true;   // slot t active and verified' '// slot t active and verified'
mut dsu_f1_back_by_exit_codes dsu $EN '        d.hal().setActive(p.si);
        d.hal().setUnbootable(p.ti);' '        if (true) return d.hal().setActive(p.si) && d.hal().setUnbootable(p.ti);'
mut dsu_f1_undo_ignores_keep dsu $EN 'undo(p, w, misc, sup, miscHead, bcbWritten && !keep, tableWritten && !keep);
            throw f;' 'undo(p, w, misc, sup, miscHead, bcbWritten, tableWritten);
            throw f;'
mut dsu_f1_undo_io_ignores_keep dsu $EN 'undo(p, w, misc, sup, miscHead, bcbWritten && !keep, tableWritten && !keep);
            throw new Failure("io"' 'undo(p, w, misc, sup, miscHead, bcbWritten, tableWritten);
            throw new Failure("io"'
mut dsu_f1_io_always_stock_safe dsu $EN 'e.getMessage(), !keep);' 'e.getMessage(), true);'
# F5 since the XGIMI set copy (lumen-fwcopy): the HB copies vbmeta_system with the rest of its set
mut dsu_f5_vbmeta_system_left_out dsu vendors/xgimi/modules/lumen-fwcopy/src/org/lumen/fwcopy/FwModel.java '            + "vbmeta_system,xgimiconfig");' '            + "xgimiconfig");'
# live HB (beta3 trial): the stock vendor_a is the running /vendor through dm-verity; a second mount is busy
MO=apps/live-installer/src/org/lumen/dsuinstall/Mounts.java
mut dsu_live_running_vendor_ignored dsu $EN '                if (run != null) {
                    d.log("stock " + base + p.s + " is the running "' '                if (false) {
                    d.log("stock " + base + p.s + " is the running "'
mut dsu_live_no_busy_fallback dsu $EN 'String held = RUNNING_STOCK.contains(base) ? heldBy(e, base) : null;' 'String held = null;'
mut dsu_live_fallback_any_stack dsu $EN '            if (!st.contains(base + p.s)) return null;' ''
mut dsu_live_fallback_any_error dsu $EN '            if (!String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT).contains("busy")) return null;' ''
mut dsu_live_mounts_no_layers dsu $MO '        if (sl != null) for (String s : sl) add(s, depth + 1, out);' ''
# live HB (beta4 trial): the VNDK blob from the stock flattened APEX; links in the stock image are stock paths again
mut dsu_live_flat_apex_ignored dsu $EN '                        if (name.equals(Apex.flatName(f))) {' '                        if (false) {'
mut dsu_live_links_by_os dsu $EN '                if (Files.isSymbolicLink(next.toPath())) {' '                if (false) {'
mut dsu_live_running_any_part dsu $EN 'String run = RUNNING_STOCK.contains(base) ? d.runningMountOf(dev) : null;' 'String run = d.runningMountOf(dev);'
# the first-start escape to the stock slot (review F4): lumen_ota.sh tostock auto, its only way back
OS=release/ota/image/lumen_ota.sh
ESC=release/ota/image/lumen_ota_escape.sh
mut f4_escape_never_tostock tostock $ESC '    if sh "$R/system/etc/lumen/lumen_ota.sh" tostock auto; then' '    if false; then'
mut f4_auto_on_marked_slot tostock $OS '    0) say "tostock auto: slot $cur is marked successful: not a first start"; return 1 ;;' '    0) ;;'
mut f4_auto_without_wipe tostock $OS '  if ! bcb_wipe lumen-firstboot; then say "tostock auto: the wipe request could not be written"; return 1; fi' '  :'
mut f4_auto_switch_without_wipe tostock $OS '  if ! bcb_wipe lumen-firstboot; then say "tostock auto: the wipe request could not be written"; return 1; fi' '  bcb_wipe lumen-firstboot || say "tostock auto: the wipe request could not be written"'
mut f4_auto_kill_switch_ignored tostock $OS '  if [ "$(getprop ro.lumen.tostock)" = 0 ]; then say "tostock auto: turned off (ro.lumen.tostock=0)"; return 1; fi' '  :'
mut f4_any_vbmeta tostock $OS '    *) TS_WHY="vbmeta$other flags $vf: no stock system in slot $other"; return 1 ;;' '    *) ;;'
mut f4_update_pending_ignored tostock $OS '  if [ -e "$R/metadata/ota/snapshot-boot" ]; then TS_WHY="an update is pending"; return 1; fi' '  :'
mut f4_merge_ignored tostock $OS '  if [ "$MS" != none ]; then' '  if false; then'
mut f4_current_slot_unchecked tostock $OS '  if [ "$HV" != "$curn" ]; then' '  if false; then'
mut f4_stock_unmarked_ok tostock $OS '    1) TS_WHY="slot $other is not marked successful (or has no tries left)"; return 1 ;;' '    1) ;;'
mut f4_in_dsu_try tostock $OS '  [ "$(getprop ro.gsid.image_running)" = 1 ] && exit 1
  mkdir -p "$D" 2>/dev/null' '  mkdir -p "$D" 2>/dev/null'
mut f4_bcb_no_wipe_data tostock $OS '  ba="recovery${NL}--wipe_data${NL}--reason=$1${NL}"' '  ba="recovery${NL}--reason=$1${NL}"'
# 1.0.10-beta6: the stock slot keeps vbmeta flags 3 after an in-DSU install; the escape needs the installer's record
mut b6_ota_flags3_any tostock $OS '    3) stock_record || { TS_WHY="vbmeta$other flags 3, $SR_WHY: no stock system in slot $other"; return 1; } ;;' '    3) ;;'
mut b6_ota_record_any_slot tostock $OS '  [ "$rs" = "$other" ] || { SR_WHY="the record names slot ${rs:-none}, not $other"; return 1; }' '  :'
mut b6_ota_record_no_table tostock $OS '  [ "$th" = "${rtab#*:}" ] ||' '  true ||'
mut b6_ota_record_no_head tostock $OS '  [ "$hd" = "${rsys#*:}" ] ||' '  true ||'
mut b6_ota_record_mapped_system tostock $OS '  hd=$(timeout 3 dd if="$sp" bs=512 skip="$ssec" count=8 2>/dev/null | sha256sum | cut -d'"' '"' -f1)' '  hd=$(timeout 3 dd if="$R/dev/block/mapper/system$other" bs=512 count=8 2>/dev/null | sha256sum | cut -d'"' '"' -f1)'
mut b6_dsu_vbmeta_s_not_written dsu $EN '            if (p.vbmetaStockNew != null) {' '            if (false) {'
mut b6_dsu_vbmeta_s_rewritten dsu $EN 'p.vbmetaStockNew = p.vbmetaFlagsStock != Avb.flags(p.vbmetaNew) ? p.vbmetaNew : null;' 'p.vbmetaStockNew = p.vbmetaNew;'
mut b6_dsu_no_record dsu $EN '            p.blobs.extra = p.stockRecord;' ''
mut b6_dsu_record_wrong_block dsu $EN '            head = b.read(first.targetData * 512L, 4096);' '            head = b.read(first.targetData * 512L + 512, 4096);'
mut b6_dsu_record_wrong_slot dsu $EN 'return "stock_slot=" + p.s + ' 'return "stock_slot=" + p.t + '
mut b6_dsu_record_wrong_table dsu $EN 'tab = Lp.slotOffsets(Lp.geometry(p.head), p.si)[0];' 'tab = Lp.slotOffsets(Lp.geometry(p.head), p.ti)[0];'
mut b6_dsu_record_bytes_not_sectors dsu $EN '"\nstock_system=" + first.targetData + ":"' '"\nstock_system=" + first.targetData * 512 + ":"'
# no way back on a user's request (the way back is the XGIMI recovery USB stick): an entry put back turns hooks red
O=apps/live-installer
mut no_return_entry hooks $O/AndroidManifest.xml '        <receiver' '        <activity-alias android:name=".Return" android:targetActivity=".InstallActivity" android:enabled="false" android:exported="true" />
        <receiver'
mut no_return_request hooks release/ota/image/lumen_ota.rc 'on property:sys.lumen.ota.request=probe' 'on property:sys.lumen.tostock.request=go
    start lumen_ota_decide

on property:sys.lumen.ota.request=probe'
# what the app Lumen OS Live is told about a model (its own engine is tested in the repository lumen-installer)
M=tools/devices/installer_index.py
mut li_g0118_unknown index $M '                models.append({"model": m, "name": name, "status": "not_yet", "board": d["hardware"]})
                continue' '                continue'
# the AIDL tables: a row that differs between the firmware tables is never sent
mut aidl_no_differ_rule aidl tools/devices/check_aidl_hal.py 'elif mine is not None and mine != theirs:' 'elif False:'
mut aidl_second_table_ignored aidl tools/devices/check_aidl_hal.py 'for path, other in tabs[1:]:' 'for path, other in tabs[1:1]:'
# a LumenInfo plan row whose V6.17.12 signature drifts from the V6.16.24 one
mut info_plan_row_drift info devices/g0130/research/aidl_codes_v61712.tsv $'GmTvManager\t34\tgetPictureMode\tint(int)\t' $'GmTvManager\t34\tgetPictureMode\tint(int, int)\t'
# a model in testing (MODELS_CHECK_ONLY of the PC installer = the DSU installer's DRY-only models = MODELS_OK without
# the models the Lumen Installer's list starts with the install open; none since the G0148 opened on 2026-11-11): the
# switch moved in one place only, or a live gate gone, turns parity red
C=installer/lib/devices.conf
SH=installer/lumen-install.sh
PS=installer/lumen-install.ps1
mut parity_check_only_added parity $C 'hb.MODEL_CONFIG=/mnt/vendor/xgimiconfig
' 'hb.MODEL_CONFIG=/mnt/vendor/xgimiconfig
hb.MODELS_CHECK_ONLY=G0148
'
mut parity_g0118_check_only parity $C 'hb.MODEL_CONFIG=/mnt/vendor/xgimiconfig
' 'hb.MODEL_CONFIG=/mnt/vendor/xgimiconfig
hb.MODELS_CHECK_ONLY=G0118
'
mut parity_g0118_not_yet parity $C 'hb.MODEL_CONFIG=/mnt/vendor/xgimiconfig
' 'hb.MODEL_CONFIG=/mnt/vendor/xgimiconfig
hb.MODELS_NOT_YET=G0118
'
mut parity_dsu_g0148_dry parity $R 'public static final boolean G0148_LIVE = true;' 'public static final boolean G0148_LIVE = false;'
mut parity_li_g0148_stops parity $M '"install": verdict == "live"} for verdict' '"install": verdict == "live" and m != "G0148"} for verdict'
mut parity_li_g0118_stops parity $M '"install": verdict == "live"} for verdict' '"install": verdict == "live" and m != "G0118"} for verdict'
mut parity_g0148_61624_ok parity $C 'hb.MODELS_OK=G0130:v6.16.24,v6.17.12 G0148:v6.17.12' 'hb.MODELS_OK=G0130:v6.16.24,v6.17.12 G0148:v6.16.24,v6.17.12'
mut parity_g0118_not_ok parity $C 'hb.MODELS_OK=G0130:v6.16.24,v6.17.12 G0148:v6.17.12 G0118:v6.17.12' 'hb.MODELS_OK=G0130:v6.16.24,v6.17.12 G0148:v6.17.12'
mut parity_g0118_61624_ok parity $C 'G0148:v6.17.12 G0118:v6.17.12' 'G0148:v6.17.12 G0118:v6.16.24,v6.17.12'
mut parity_g0118_product parity $C 'G0118:Product_dapenghm' 'G0118:Product_dapengfhm'
mut parity_sh_gate_flash parity $SH '    abf_device
    abf_live_gate
    abf_vbmeta_check flash' '    abf_device
    abf_vbmeta_check flash'
mut parity_sh_gate_all parity $SH '    abf_live_gate
    # --gapps-zip' '    # --gapps-zip'
mut parity_sh_gate_gapps parity $SH '    abf_live_gate
    abf_gapps_lumen
    # the same add-on' '    abf_gapps_lumen
    # the same add-on'
mut parity_sh_check_kept parity $SH '  abf_check_only || state_set step_check done' '  state_set step_check done'
mut parity_ps_gate_flash parity $PS '    Abf-Device
    Abf-Live-Gate
    Abf-Vbmeta-Check flash' '    Abf-Device
    Abf-Vbmeta-Check flash'
mut parity_ps_gate_gapps parity $PS '    Abf-Live-Gate
    Abf-Gapps-Lumen
    # the same add-on' '    Abf-Gapps-Lumen
    # the same add-on'
mut parity_ps_never_check_only parity $PS "-split ' ') -ccontains \$script:AbfModel))" "-split ' ') -ccontains 'none'))"
# the PC installer (sh, ps1): slow, only with MUT_ONLY=inst_ / ps1_
if [ -n "${MUT_ONLY:-}" ]; then
  I=installer/lumen-install.sh
  mut inst_no_revision inst $I '[ -z "$P_MODELS_OK" ] || abf_revision "$code"' ':'
  mut inst_any_table_fw inst $I '    fv=$(abf_model_fw "$ABF_MODEL")' '    fv=$P_VENDOR_OK'
  mut inst_first_from_only inst $I '      froms="$froms $from" ;;' '      [ -n "$froms" ] || froms=" $from" ;;'
  mut inst_not_yet_as_other inst $I 'if [ "$board" = "$P_BOARD" ] && [ -n "$code" ] && case " $P_MODELS_NOT_YET "' 'if false && case " $P_MODELS_NOT_YET "'
  # the expectation comes from the DSU installer's table (G0148 live since 2026-11-11), so the switch put back into
  # lib/devices.conf only refuses its flash and the suite turns red; a live gate gone fails the synthetic check-only
  # cases (syn_conf)
  mut inst_check_only_added inst $C 'hb.MODEL_CONFIG=/mnt/vendor/xgimiconfig
' 'hb.MODEL_CONFIG=/mnt/vendor/xgimiconfig
hb.MODELS_CHECK_ONLY=G0148
'
  mut inst_gate_flash inst $I '    abf_device
    abf_live_gate
    abf_vbmeta_check flash' '    abf_device
    abf_vbmeta_check flash'
  mut inst_gate_all inst $I '    abf_live_gate
    # --gapps-zip' '    # --gapps-zip'
  mut inst_gate_gapps inst $I '    abf_live_gate
    abf_gapps_lumen
    # the same add-on' '    abf_gapps_lumen
    # the same add-on'
  mut inst_check_kept inst $I '  abf_check_only || state_set step_check done' '  state_set step_check done'
  mut ps1_check_only_added ps1 $C 'hb.MODEL_CONFIG=/mnt/vendor/xgimiconfig
' 'hb.MODEL_CONFIG=/mnt/vendor/xgimiconfig
hb.MODELS_CHECK_ONLY=G0148
'
  mut ps1_gate_flash ps1 $PS '    Abf-Device
    Abf-Live-Gate
    Abf-Vbmeta-Check flash' '    Abf-Device
    Abf-Vbmeta-Check flash'
fi

[ "$LEFT" = 0 ] || echo "hb_revisions_mutate: $LEFT checks of the suites ${MUT_SKIP_SUITES} left out (MUT_SKIP_SUITES)"
echo "hb_revisions_mutate: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
