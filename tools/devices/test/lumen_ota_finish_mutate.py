#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of 'lumen_ota.sh finish' (the last copy before the slot switch, 2026-12-02): every one must turn
tools/devices/test/lumen_ota_finish_test.sh red. Each mutant runs on a scratch copy of the script (LUMEN_OTA_SCRIPT),
never the tree, with one shell (sh).

  python3 tools/devices/test/lumen_ota_finish_mutate.py [NAME ...]
Exit 0 only when the clean copy passes and every mutant is killed.
"""
import os
import shutil
import subprocess
import sys
import tempfile

G = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
SCRIPT = os.path.join(G, "release/ota/image/lumen_ota.sh")
TEST = os.path.join(G, "tools/devices/test/lumen_ota_finish_test.sh")

MUTANTS = [
    ("no_sync_first", "    sync; fin_flush \"$src\" \"$dst\"\n    h1=", "    h1="),
    ("no_flush_before_check", "      sync; fin_flush \"$dst\" \"$src\"\n", "      sync\n"),
    ("copy_unchecked", "      if [ \"$h1\" = \"$h2\" ] && [ \"$h1\" = \"$h3\" ]; then", "      if true; then"),
    ("running_half_not_reread", "      if [ \"$h1\" = \"$h2\" ] && [ \"$h1\" = \"$h3\" ]; then",
     "      if [ \"$h1\" = \"$h2\" ]; then"),
    ("copy_not_reread", "      if [ \"$h1\" = \"$h2\" ] && [ \"$h1\" = \"$h3\" ]; then",
     "      if [ \"$h1\" = \"$h3\" ]; then"),
    ("one_try", "FINISH_TRIES=2", "FINISH_TRIES=1"),
    ("no_never_list", "    case \"$FINISH_NEVER\" in *\" $n \"*) fin_bad \"never $n\" ;; esac\n", ""),
    ("vbmeta_allowed", "FINISH_NEVER=\" vbmeta ", "FINISH_NEVER=\" "),
    ("slot_names_allowed", "*[!a-z0-9_]*|*_a|*_b) fin_bad", "*[!a-z0-9_]*) fin_bad"),
    ("pending_allowed", "  [ \"$(getprop sys.lumen.ota)\" = pending ] && fin_bad \"pending\"\n", ""),
    ("sizes_ignored", "[ -n \"$zs\" ] && [ \"$zs\" -gt 0 ] && [ \"$zs\" = \"$zd\" ] ||", "[ -n \"$zs\" ] ||"),
    ("missing_half_ok", "  [ -e \"$src\" ] && [ -e \"$dst\" ] || { FWHY=\"no $1 in both halves\"; return 2; }\n", ""),
    ("ok_before_copy", "  setprop sys.lumen.ota.finish copying\n", "  setprop sys.lumen.ota.finish ok\n"),
    ("wrong_direction", "  src=$R/dev/block/by-name/$1$cur; dst=$R/dev/block/by-name/$1$other",
     "  src=$R/dev/block/by-name/$1$other; dst=$R/dev/block/by-name/$1$cur"),
    ("ok_on_failure", "    fin_one \"$n\" || fin_bad \"$FWHY\"", "    fin_one \"$n\" || true"),
    ("write_error_ok", "      fw=write\n", "      fw=changed\n"),
]


def run(script):
    env = dict(os.environ, LUMEN_OTA_SCRIPT=script, SH="sh")
    r = subprocess.run(["sh", TEST], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return r.returncode == 0


def main(names):
    src = open(SCRIPT, encoding="utf-8").read()
    w = tempfile.mkdtemp(prefix="lumen_ota_finish_mut.")
    try:
        clean = os.path.join(w, "lumen_ota.sh")
        shutil.copy(SCRIPT, clean)
        if not run(clean):
            print("CLEAN COPY FAILS: fix the test first")
            return 1
        killed = alive = broken = 0
        for name, old, new in MUTANTS:
            if names and name not in names:
                continue
            if src.count(old) != 1:
                print("BROKEN %s (the line is not there once)" % name)
                broken += 1
                continue
            m = os.path.join(w, name + ".sh")
            open(m, "w", encoding="utf-8").write(src.replace(old, new))
            if run(m):
                print("ALIVE  %s" % name)
                alive += 1
            else:
                print("KILLED %s" % name)
                killed += 1
        print("lumen_ota finish mutants: killed=%d alive=%d broken=%d" % (killed, alive, broken))
        return 0 if alive == 0 and broken == 0 else 1
    finally:
        shutil.rmtree(w, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
