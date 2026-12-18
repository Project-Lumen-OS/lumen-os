#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutation check of the Google services add-on's boot script (release/ota/image/lumen_gapps_addon.sh) against its host
test (release/ota/test/gapps.sh): every mutant below changes one rule of the update-slot exception, of the boot
log, of the shared Google services signal or of the one repair of the add-on's superblock, and the cases named with it
must turn red. A mutant that stays green means the test does not hold that
rule. Each mutant runs in its own copy of the files gapps.sh reads, under sh only. On the Mac, no projector:
    python3 release/ota/test/gapps_mutate.py           all mutants
    python3 release/ota/test/gapps_mutate.py 3 7       only these (1-based)
Exit status 0 only when every mutant was killed and the unchanged copy is green."""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
GSI = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
SCRIPT = "release/ota/image/lumen_gapps_addon.sh"
FILES = ["release/ota/image", "release/ota/test/gapps.sh", "release/ota/test/stubs", "release/ota/test/gapps_fixture.py",
         "release/ota/gapps_allow.py", "tools/lumen/nogms_remove.txt", "installer/lib/gapps_fill.sh",
         "installer/lib/gapps_allow.txt", "release/ota/test/gapps_heads"]

# (what it breaks, text in lumen_gapps_addon.sh, replacement, case prefixes that must fail)
MUTANTS = [
    ("update slot never recognised", '[ "$upd" = 1 ] && [ "$(getprop ro.lumen.ota.gate)" != 0 ] || return 1',
     '[ "$upd" = 9 ] && [ "$(getprop ro.lumen.ota.gate)" != 0 ] || return 1', ["ota_slot_keeps_addon"]),
    ("every slot an update slot", '[ "$upd" = 1 ] && [ "$(getprop ro.lumen.ota.gate)" != 0 ] || return 1',
     '[ "$upd" = 1 ] && [ "$(getprop ro.lumen.ota.gate)" != 0 ] || return 0', ["ota_slot_indicator_own"]),
    ("gate switch ignored", '[ "$upd" = 1 ] && [ "$(getprop ro.lumen.ota.gate)" != 0 ] || return 1',
     '[ "$upd" = 1 ] || return 1', ["ota_slot_gate_off"]),
    ("no_rollback ignored", '[ "$nr" != "$cur" ]', '[ "$nr" != "_x" ]', ["ota_slot_no_rollback_off"]),
    ("indicator compared with itself", '[ -z "$src" ] || [ "$src" = "$cur" ] || upd=1',
     '[ -z "$src" ] || [ "$src" = "$src" ] || upd=1', ["ota_slot_keeps_addon", "log_update_slot"]),
    ("no indicator = update slot", '[ -z "$src" ] || [ "$src" = "$cur" ] || upd=1', '[ "$src" = "$cur" ] || upd=1',
     ["off_after_failed_starts", "log_off"]),
    ("update slot still writes the marker",
     "    if ota_waits; then\n", '    if ota_waits; then\n      echo "$rn $cur $bid" > "$OFF"\n',
     ["ota_slot_keeps_addon"]),
    ("update slot turned off for this start", "Google services stay on (the OTA gate rolls the update back by itself)\"\n",
     "Google services stay on (the OTA gate rolls the update back by itself)\"; fail off \"update slot\"\n",
     ["ota_slot_keeps_addon", "ota_slot_attempt4"]),
    ("threshold moved", 'if [ "$s" = "$cur" ] && [ "$rn" -ge 3 ]; then', 'if [ "$s" = "$cur" ] && [ "$rn" -ge 4 ]; then',
     ["off_after_failed_starts", "log_off"]),
    ("no log line for ok", 'glog "ok: $n files ($fs${REP:+, $REP})"\n', '\n', ["log_ok", "log_two_boots", "log_rotate"]),
    ("no log line for a failure", '  glog "$1${2:+: $2}"\n', '', ["log_bad", "log_off", "log_slow"]),
    ("log before the partition check", "LOGON=                 #", "LOGON=1                #", ["log_none_nothing"]),
    ("log never rotated", '-size +16384c 2>/dev/null)" ] || mv -f', '-size +99999999c 2>/dev/null)" ] || mv -f',
     ["log_rotate"]),
    ("log keeps growing in place", 'mv -f "$LOG" "${LOG%.txt}.old" 2>/dev/null', ': "$LOG" 2>/dev/null', ["log_rotate"]),
    ("log without the time", ': $1 ($ms ms)"', ': $1"', ["log_ok", "log_bad"]),
    ("log without the update flag", "update ${upd:-0}:", "update 0:", ["log_update_slot"]),
    ("log without the start number", "start ${rn:-?}", "start ?", ["log_ok"]),
    ("log overwritten every start", '2>/dev/null >> "$LOG"', '2>/dev/null > "$LOG"', ["log_two_boots"]),
    ("log open error printed", '2>/dev/null >> "$LOG"', '>> "$LOG"', ["log_unwritable"]),
    # the shared signal sys.lumen.gapps (the Google sign-in helper of every model starts on it)
    ("no shared signal", '  setprop sys.lumen.gapps "$sv"\n', '', ["ok", "none_no_partition", "skip_google_edition"]),
    ("shared signal after the old name", '  setprop sys.lumen.gapps "$sv"\n  setprop sys.lumen.gapps_addon "$1"\n',
     '  setprop sys.lumen.gapps_addon "$1"\n  setprop sys.lumen.gapps "$sv"\n', ["ok", "none_no_partition"]),
    ("shared signal ok in the old word", "ok) sv=mounted:$NOV ;;", "ok) sv=ok ;;", ["ok"]),
    ("shared signal without the overlay count", "  NOV=$((NOV + 1))\n", "", ["ok"]),
    ("the Google edition not builtin", "skip) sv=builtin ;;", "skip) sv=skip ;;", ["skip_google_edition"]),
    ("the Google edition as an add-on", "skip) sv=builtin ;;", "skip) sv=mounted:1 ;;", ["skip_google_edition"]),
    ("a failure said as on", "*) sv=$1 ;;", "*) sv=builtin ;;", ["none_no_partition", "bad_mount_erofs_refused"]),
    # the one repair (sbfix): every guard of the exact match, the one-time marker, the read-only flag, the write, the
    # read-back; each mutant must turn the cases of that guard red
    ("repair: anything before the superblock", '  [ -z "$(hx 0 1024 | tr -d 0)" ] || { echo boot-area; return; }\n', '',
     ["repair_refused_boot_area"]),
    ("repair: no erofs magic", "*) echo magic; return ;;", "*) ;;", ["repair_refused_magic"]),
    ("repair: a superblock checksum", "p=$p$Z8$Z8;", "p=$p????????????????;", ["repair_refused_checksum"]),
    ("repair: another block size", "p=${p}0c002400;", "p=${p}????2400;", ["repair_refused_layout"]),
    ("repair: any inode count", "p=$p????000000000000;", "p=$p????????????????;", ["repair_refused_inodes"]),
    ("repair: any build time", "p=${p}80075c4900000000$Z8;", "p=${p}????????????????$Z8;", ["repair_refused_time"]),
    ("repair: any uuid", "p=$p????????$Z8$Z8$Z8$Z8$Z8$Z8;", "p=$p????????$Z8$Z8????????????????????????????????;",
     ["repair_refused_uuid"]),
    ("repair: any name and incompat", "p=$p$1;", "p=$p" + "?" * 40 + ";", ["repair_refused_mark", "repair_refused_incompat"]),
    ("repair: any tail", "p=$p$Z8$Z8$Z8$Z8$Z8$Z8$Z8$Z8$Z8$Z8$Z8;", "p=$p*;", ["repair_refused_tail"]),
    ("repair: any root inode", '  case "$(hx 1152 84)" in $GSB_ROOT) ;; *) echo root; return ;; esac\n', '',
     ["repair_refused_root"]),
    ("repair: blocks beyond the partition", '  [ "$b" -ge 2 ] && [ $((b * 8)) -le "$n" ] || echo size\n', '',
     ["repair_refused_size"]),
    ("repair: no partition size", '  case "$b.$n" in *[!0-9.]*|.*|*.) echo size; return ;; esac\n', '',
     ["repair_refused_no_size"]),
    ("repair: tried twice", '  if [ -z "$why" ] && [ -e "$FIX" ]; then', '  if false; then',
     ["repair_refused_tried", "repair_failed_write"]),
    ("repair: in check too", '  [ "$MODE" = boot ] || return 1\n', '', ["repair_check_never"]),
    ("repair: over the budget", '  budget repair\n', '', ["repair_over_budget"]),
    ("repair: written while read-only", 'blockdev --setrw "$dev" 2>/dev/null || { REP="repair:refused read-only"; say "$REP"; return 1; }',
     'blockdev --setrw "$dev" 2>/dev/null', ["repair_refused_read_only"]),
    ("repair: written without its marker", '    blockdev --setro "$dev" 2>/dev/null; REP="repair:refused marker"; say "$REP"; return 1; }',
     '    : ; }', ["repair_marker_unwritable"]),
    ("repair: marker after the write", '  echo "try $cur $bid" 2>/dev/null > "$FIX" || {', '  true || {', ["repair_broken_head"]),
    ("repair: left read-write", '  blockdev --setro "$dev" 2>/dev/null || say "cannot set $dev read-only"\n', '',
     ["repair_broken_head", "repair_failed_write"]),
    ("repair: read back from the cache", '  blockdev --flushbufs "$dev" 2>/dev/null\n', '', ["repair_broken_head"]),
    ("repair: not read back", 'then why=$(sbwhy "$GSB_NEW"); else', 'then why=; else', ["repair_failed_readback"]),
    ("repair: a failed write unseen", 'if [ "$wr" = 0 ]; then', 'if true; then', ["repair_failed_write"]),
    ("repair: no fsync", "conv=notrunc,fsync", "conv=notrunc", ["repair_broken_head"]),
    ("repair: another offset", "seek=1088 count=20", "seek=1089 count=20", ["repair_broken_head"]),
    ("repair: another name", "printf 'lumen_gapps\\000", "printf 'lumen_gappz\\000", ["repair_broken_head"]),
    ("repair: read back against the old mark", "GSB_NEW=6c756d656e5f6761707073000000000000000000",
     "GSB_NEW=6c756d656e5f67617070735f6164646f6e000000", ["repair_broken_head"]),
    ("repair: no done marker", '  echo "done $cur $bid" 2>/dev/null > "$FIX"\n', '', ["repair_broken_head"]),
    ("repair: no fail marker", '    echo "fail $cur $bid $why" 2>/dev/null > "$FIX"\n', '', ["repair_failed_write"]),
    ("repair: at every start", "mnt || { sbfix && mnt; } ||", "{ sbfix; mnt; } ||", ["repair_fixed_head", "ok"]),
    ("repair: not said in the ok line", 'glog "ok: $n files ($fs${REP:+, $REP})"', 'glog "ok: $n files ($fs)"',
     ["repair_broken_head"]),
    ("repair: not said in the failure", 'fail bad:mount "$dev${REP:+ ($REP)}"', 'fail bad:mount "$dev"',
     ["repair_refused_mark", "log_bad"]),
]


def copy_tree(dst):
    for f in FILES:
        s, d = os.path.join(GSI, f), os.path.join(dst, f)
        os.makedirs(os.path.dirname(d), exist_ok=True)
        if os.path.isdir(s):
            shutil.copytree(s, d)
        else:
            shutil.copy2(s, d)


def run(tree, prefixes):
    env = dict(os.environ, GAPPS_SHELLS="sh")
    for p in prefixes:
        r = subprocess.run(["sh", os.path.join(tree, "release/ota/test/gapps.sh"), p], env=env,
                           capture_output=True, text=True, timeout=600)
        if r.returncode != 0:
            return False, p
    return True, None


def main(argv):
    pick = [int(a) for a in argv] or list(range(1, len(MUTANTS) + 1))
    killed = survived = 0
    with tempfile.TemporaryDirectory(prefix="gapps_mutate.") as tmp:
        base = os.path.join(tmp, "base")
        copy_tree(base)
        allp = sorted({p for m in MUTANTS for p in m[3]})
        ok, bad = run(base, allp)
        if not ok:
            print(f"FAIL the unchanged copy is red on {bad}")
            return 1
        print(f"ok   unchanged copy green on {len(allp)} case groups")
        for i in pick:
            what, old, new, cases = MUTANTS[i - 1]
            tree = os.path.join(tmp, f"m{i}")
            copy_tree(tree)
            path = os.path.join(tree, SCRIPT)
            text = open(path, encoding="utf-8").read()
            if text.count(old) != 1:
                print(f"FAIL {i:2} {what}: the text occurs {text.count(old)} times")
                survived += 1
                continue
            open(path, "w", encoding="utf-8").write(text.replace(old, new))
            green, _ = run(tree, cases)
            if green:
                survived += 1
                print(f"FAIL {i:2} {what}: SURVIVED ({', '.join(cases)} stay green)")
            else:
                killed += 1
                print(f"ok   {i:2} {what}: killed")
            shutil.rmtree(tree)
    print(f"gapps_mutate: {killed} killed, {survived} survived")
    return 0 if survived == 0 else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
