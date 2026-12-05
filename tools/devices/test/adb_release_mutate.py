#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""adb_release_mutate.py: the mutants of tools/devices/test/adb_release_guard.py. Each one puts back a way a release
image of some model becomes an adb shell for the LAN (the RS30 betas up to rs30-pub-1204 were the first) into a scratch
copy of the tree; the guard must go red on every one and be green on the unmutated copy.

    python3 -B tools/devices/test/adb_release_mutate.py [--root GSI]     exit 0 = every mutant killed
"""
import argparse
import os
import shutil
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
PARTS = ("devices", "vendors", "tools/build", "tools/devices", "build-logic/image", "release/image", "release/ota/image")
ROOT = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
sys.path.insert(0, os.path.join(ROOT, "tools", "devices"))
import layered  # noqa: E402  # pyright: ignore[reportMissingImports]
# the vendor layer's data by its path under vendors/<vendor>/ (tools/arch/layers.py L1: no vendor named here)
RS30 = layered.vendor_path(ROOT, "lines/rs30/rs30.toml")
PUB = layered.vendor_path(ROOT, "lines/rs30/image/rs30_prop_pub.txt")
MIRA = layered.vendor_path(ROOT, "lines/mira/mira.toml")
STEPS = "devices/g0155/image/steps.tsv"
# name, file, anchor (exactly once), replacement
MUTANTS = [
    ("rs30 netadb in every variant (the shipped bug)", STEPS, "test\tplace\tx50_netadb.rc\t", "*\tplace\tx50_netadb.rc\t"),
    ("rs30 pub without product ro.adb.secure=1", PUB, "+ro.adb.secure=1\n", ""),
    ("rs30 pub product ro.adb.secure=0", PUB, "+ro.adb.secure=1\n", "+ro.adb.secure=0\n"),
    ("rs30 pub system ro.adb.secure=0", PUB, "[system]\n", "[system]\nro.adb.secure=0\n"),
    ("rs30 pub ro.adb.secure=1 only in system (the vendor wins)", PUB, "+ro.adb.secure=1\n", "",
     "[system]\n", "[system]\nro.adb.secure=1\n"),
    ("rs30 recipe back to test images only", RS30, " pub:[0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3}(-(beta|rc)[0-9]{1,2})?'\n", "'\n"),
    ("rs30 pub takes the test prop file", RS30, "'var.PROPF.pub' = 'rs30_prop_pub.txt'\n", ""),
    ("MIRA line overrides to test images only", MIRA, "remote_dir = '{codename}-out'\n",
     "remote_dir = '{codename}-out'\nversion = 'test:t[0-9]|t[0-9][0-9]'\n"),
    ("X50 recipe places netadb in pub images", "devices/g0111/image/steps.tsv", "test,!image\tplace\tx50_netadb.rc\t",
     "!image\tplace\tx50_netadb.rc\t"),
    ("TITAN pub prop sets ro.adb.secure=0", "devices/h0061/image/h0061_prop_pub.txt", "[product]\n", "[product]\nro.adb.secure=0\n"),
    ("HB release keeps the test line ro.adb.secure=0", "devices/g0130/image/props.tsv",
     "rel\trows\thb_prop.txt\t^(ro\\.adb\\.secure=0|", "rel\trows\thb_prop.txt\t^("),
    ("Z9X product prop ro.adb.secure=0", "devices/g0082/image/product_prop_v1.txt", "\nro.adb.secure=1\n", "\nro.adb.secure=0\n"),
    ("Play 6 converter no longer secures adb", "release/image/release_image.sh", "ro.adb.secure=1", "ro.adb.secure=X", "*"),
]


def copy_tree(root, dst):
    files = subprocess.run(["git", "-C", root, "ls-files", "-co", "--exclude-standard", "--"] + list(PARTS),
                           capture_output=True, text=True, check=True).stdout.split("\n")
    for f in filter(None, files):
        s = os.path.join(root, f)
        if os.path.isfile(s):
            os.makedirs(os.path.dirname(os.path.join(dst, f)), exist_ok=True)
            shutil.copy2(s, os.path.join(dst, f))


def guard(scratch):
    r = subprocess.run([sys.executable, "-B", os.path.join(scratch, "tools", "devices", "test", "adb_release_guard.py"),
                        "--root", scratch, "--quiet"], capture_output=True, text=True)
    return r.returncode, r.stdout + r.stderr


def apply(text, edits):
    """edits: (anchor, replacement, [anchor, replacement...] [, "*" = every anchor]): text, or None on a bad anchor"""
    every = edits[-1] == "*"
    pairs = edits[:-1] if every else edits
    for i in range(0, len(pairs), 2):
        a, b = pairs[i], pairs[i + 1]
        n = text.count(a)
        if n == 0 or (n != 1 and not every):
            return None
        text = text.replace(a, b)
    return text


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=ROOT)
    a = ap.parse_args(argv)
    scratch = tempfile.mkdtemp(prefix="adb_release_mut.")
    try:
        copy_tree(os.path.abspath(a.root), scratch)
        rc, out = guard(scratch)
        if rc != 0:
            print(out)
            print("adb_release_mutate: BASELINE not green (unmutated guard rc %d)" % rc)
            return 1
        killed, bad = 0, []
        for name, path, *edits in MUTANTS:
            p = os.path.join(scratch, path)
            orig = open(p, encoding="utf-8").read()
            new = apply(orig, edits)
            if new is None:
                bad.append("BROKEN %s: anchor not found exactly once in %s" % (name, path))
                continue
            open(p, "w", encoding="utf-8").write(new)
            try:
                rc, out = guard(scratch)
            finally:
                open(p, "w", encoding="utf-8").write(orig)
            fails = [l for l in out.splitlines() if l.startswith("FAIL ")]
            if rc == 1 and fails:
                killed += 1
                print("killed   %s: %s" % (name, fails[0][5:][:150]))
            else:
                bad.append("SURVIVED %s (rc %d)" % (name, rc))
        for b in bad:
            print(b)
        print("adb_release_mutate: %d/%d killed" % (killed, len(MUTANTS)))
        return 0 if killed == len(MUTANTS) and not bad else 1
    finally:
        shutil.rmtree(scratch, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
