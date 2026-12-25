#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of 'lumen_ota.sh next' (Lumen OS Live's "Restart and reinstall with VERSION"): every one
must turn tools/devices/test/lumen_ota_test.sh red (its cases live_next*, live_next_not_live). Each mutant runs on a
scratch copy of release/ota/image (LUMEN_OTA_IMG), never the tree, with one shell (sh).

  python3 tools/devices/test/lumen_ota_next_mutate.py [NAME ...]
Exit 0 only when the clean copy passes and every mutant is killed.
"""
import os
import shutil
import subprocess
import sys
import tempfile

G = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
IMG = os.path.join(G, "release/ota/image")
TEST = os.path.join(G, "tools/devices/test/lumen_ota_test.sh")
CASES = ("live_next", "live_next_not_live")

MUTANTS = [
    ("version_unchecked", "  printf '%s\\n' \"$v\" | grep -qxE '[0-9]+\\.[0-9]+\\.[0-9]+(-[0-9a-z]+)*' || next_bad", "  true || next_bad"),
    ("version_long", "  [ ${#v} -le 40 ] || next_bad \"version too long\"\n", ""),
    ("models_unchecked", "  case \"$m\" in ''|*[!A-Z0-9,]*) next_bad \"models", "  case \"$m\" in x) next_bad \"models"),
    ("models_with_spaces", "$(getprop ro.lumen.models | tr ' ' ',')", "$(getprop ro.lumen.models)"),
    ("models_lower_case", "*[!A-Z0-9,]*) next_bad \"models", "*[!A-Za-z0-9,]*) next_bad \"models"),
    ("no_models_line", "printf 'version=%s\\nmodels=%s\\n' \"$v\" \"$m\"", "printf 'version=%s\\n' \"$v\""),
    ("readable_by_all", "chmod 600 \"$t\"", "chmod 644 \"$t\""),
    ("not_live_allowed", "[ \"$1\" = next ] && next_bad not_live\n", ""),
    ("no_answer", "    setprop sys.lumen.ota.next ok\n", ""),
    ("rc_no_trigger", "on property:sys.lumen.ota.request=next\n    start lumen_ota_next\n", ""),
    ("rc_not_su", "lumen_ota.sh next\n    user root\n    group root system\n    seclabel u:r:su:s0",
     "lumen_ota.sh next\n    user root\n    group root system\n    seclabel u:r:shell:s0"),
]


def run(img):
    env = dict(os.environ, LUMEN_OTA_IMG=img, SH="sh")
    for c in CASES:
        r = subprocess.run(["sh", TEST, c], env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        if r.returncode != 0:
            return False, r.stdout.decode("utf-8", "replace")
    return True, ""


def main(names):
    scratch = tempfile.mkdtemp(prefix="lumen_ota_next_mut.")
    try:
        clean = os.path.join(scratch, "clean")
        shutil.copytree(IMG, clean)
        ok, out = run(clean)
        if not ok:
            print("FAIL clean copy is red:\n" + out[-2000:])
            return 1
        print("ok   clean copy passes")
        bad = 0
        for name, old, new in MUTANTS:
            if names and name not in names:
                continue
            img = os.path.join(scratch, name)
            shutil.copytree(IMG, img)
            f = os.path.join(img, "lumen_ota.rc" if name.startswith("rc_") else "lumen_ota.sh")
            s = open(f, encoding="utf-8").read()
            if s.count(old) != 1:
                print("STALE %s: the text to change is there %d times" % (name, s.count(old)))
                bad += 1
                continue
            open(f, "w", encoding="utf-8").write(s.replace(old, new))
            ok, _ = run(img)
            print(("ALIVE  " if ok else "KILLED ") + name)
            bad += 1 if ok else 0
            shutil.rmtree(img, ignore_errors=True)
        print("lumen_ota next mutants: %d alive or stale" % bad)
        return 1 if bad else 0
    finally:
        shutil.rmtree(scratch, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
