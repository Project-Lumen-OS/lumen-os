#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""trial_check_mutate.py: every mutant of tools/devices/trial_check.py must turn trial_check_test.sh red.

    python3 tools/devices/test/trial_check_mutate.py      (MKFS_EROFS as for the test)
Each mutant is one text edit of a copy of the script (or, with a fourth field, of the library it imports: the
reader table lives in installer_catalog.py) next to copies of the libraries it imports; the test runs that copy
(TRIAL_CHECK). The unmutated copy must pass first, else nothing is proven (exit 2).
"""
import os
import shutil
import subprocess
import sys
import tempfile

G = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
SRC = os.path.join(G, "tools", "devices")
TEST = os.path.join(SRC, "test", "trial_check_test.sh")

MUTANTS = [
    ("no_shared_marker", '    ("system/etc/lumen/blobs.conf", "shared reader"),', "", "installer_catalog.py"),
    ("no_x50_marker", '    ("system/etc/lumen/blobs_stock_dsu.sh", "x50 reader"),', "", "installer_catalog.py"),
    ("wrong_shared_path", '"system/etc/lumen/blobs.conf"', '"system/etc/lumen/blobs_allow.txt"', "installer_catalog.py"),
    ("reader_first_only", '            return how\n    return ""', '            return how\n        break\n    return ""',
     "installer_catalog.py"),
    ("google_path", 'GOOGLE_ADDON = "system/etc/init/lumen_gapps_addon.rc"', 'GOOGLE_ADDON = "system/etc/init/lumen_blobs.rc"'),
    ("google_always", '"install" if e.exists(GOOGLE_ADDON) else "none"', '"install"'),
    ("none_is_stock", '("none", google, "no stock-slot reader")', '("stock", google, "no stock-slot reader")'),
    ("how_ignored", 'if how else ("none"', 'if True else ("none"'),
    ("unknown_is_stock", 'return "unknown", "none"', 'return "stock", "none"'),
    ("not_counted", 'bad += v[0] != "stock"', 'bad += v[0] == "none"'),
    ("rc_zero", "return 1 if bad else 0", "return 0"),
    ("all_ways", 'if b.get("way") == "trial"]', 'if b.get("way") != "nothing"]'),
    ("no_way_filter_inverted", 'if b.get("way") == "trial"]', 'if b.get("way") != "trial"]'),
    ("from_ignored", "    if not src:\n        return url_reader(url)", "    if True:\n        return url_reader(url)"),
    ("tag_dropped", "return file_reader(os.path.join(src, tag, name))", "return file_reader(os.path.join(src, name))"),
    ("cache_one_block", "            if i not in blocks:", "            if not blocks:"),
    ("short_read_ok", '                raise OSError("read past the end at %d" % off)', "                break"),
    ("usage_flag_free", '(len(argv) == 2 or argv[2] == "--from")', "True"),
    ("summary_count", '% (bad, len(rows))', '% (bad, len(rows) + 1)'),
]


def run(script, env):
    e = dict(os.environ, TRIAL_CHECK=script, **env)
    p = subprocess.run(["sh", TEST], env=e, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    return p.returncode, p.stdout


def main():
    origs = {}
    for n in ["trial_check.py"] + [m[3] for m in MUTANTS if len(m) > 3]:
        with open(os.path.join(SRC, n)) as f:
            origs[n] = f.read()
    work = tempfile.mkdtemp(prefix="trial_check_mutate.")
    lib = os.path.join(work, "tools", "devices")
    os.makedirs(lib)
    for n in os.listdir(SRC):
        if n.endswith(".py"):
            shutil.copy(os.path.join(SRC, n), lib)
    script = os.path.join(lib, "trial_check.py")
    try:
        rc, out = run(script, {})
        if rc != 0:
            print(out)
            print("trial_check_mutate: the unmutated copy is red, nothing proven")
            return 2
        survived = []
        for m in MUTANTS:
            name, old, new, target = (m + ("trial_check.py",))[:4]
            orig, path = origs[target], os.path.join(lib, target)
            if orig.count(old) != 1:
                print("BAD  %s: anchor found %d times" % (name, orig.count(old)))
                survived.append(name)
                continue
            with open(path, "w") as f:
                f.write(orig.replace(old, new))
            rc, out = run(script, {})
            with open(path, "w") as f:
                f.write(orig)
            red = [ln for ln in out.splitlines() if ln.startswith("FAIL")]
            if rc == 0:
                survived.append(name)
                print("LIVE %s" % name)
            else:
                print("dead %s (%s)" % (name, red[0] if red else "rc %d" % rc))
        print("trial_check_mutate: %d killed, %d survived %s" % (len(MUTANTS) - len(survived), len(survived),
                                                              " ".join(survived)))
        return 1 if survived else 0
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
