#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""layers_test.py: tools/arch/layers.py on a scratch copy of the tracked tree: green unmutated, and each mutant (one
new violation per rule L1..L6, a stale KNOWN row two ways, a broken KNOWN row) turns it red with the right line.
  python3 -B tools/arch/test/layers_test.py"""
import os
import re
import shutil
import subprocess
import sys
import tempfile

G = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
FAILS = []


def ok(cond, what):
    print(("ok   " if cond else "FAIL ") + what)
    if not cond:
        FAILS.append(what)


def check(t):
    r = subprocess.run([sys.executable, "-B", os.path.join(t, "tools/arch/layers.py"), "check", "--root", t],
                       capture_output=True, text=True)
    return r.returncode, r.stdout + r.stderr


def known_rows(t):
    return [ln.rstrip("\n").split("\t") for ln in open(os.path.join(t, "tools/arch/KNOWN_LAYERS.tsv"), encoding="utf-8")
            if ln.strip() and not ln.startswith("#")]


def main():
    files = subprocess.run(["git", "ls-files", "-z"], cwd=G, capture_output=True, text=True, check=True).stdout
    files = [f for f in files.split("\0") if f and os.path.isfile(os.path.join(G, f))]
    t = tempfile.mkdtemp(prefix="layers_test.")
    try:
        for f in files + [f for f in ("tools/arch/layers.py", "tools/arch/KNOWN_LAYERS.tsv") if f not in files]:
            os.makedirs(os.path.dirname(os.path.join(t, f)), exist_ok=True)
            shutil.copy2(os.path.join(G, f), os.path.join(t, f))
        rc, out = check(t)
        ok(rc == 0 and "check GREEN" in out, "unmutated copy of the tree is green (%s)" % out.strip().splitlines()[-1:])
        if rc:
            print(out[-3000:])
            return 1
        rows = known_rows(t)
        k = {r: [p for q, p in rows if q == r] for r in ("L1", "L2", "L3", "L4", "L5", "L6")}

        def mutant(name, apply, rule, path, kind="new"):
            undo = apply()
            try:
                rc, out = check(t)
                want = "%s %s: %s" % (rule, kind if kind == "new" else "stale KNOWN row", path)
                ok(rc == 1 and want in out, "%s: red with '%s'%s" % (name, want, "" if rc == 1 and want in out else
                                                                        " (got rc=%d: %s)" % (rc, out.strip()[-400:])))
            finally:
                undo()
            rc, out = check(t)
            ok(rc == 0, "%s: green again after the undo" % name)

        def write(rel, data, mode="w"):
            """write (mode w) or append (a) data to rel; returns the undo (the old bytes back, or the file and the
            folders it needed gone)"""
            p = os.path.join(t, rel)
            old = open(p, "rb").read() if os.path.isfile(p) else None
            made = []
            d = os.path.dirname(p)
            while not os.path.isdir(d):
                made.append(d)
                d = os.path.dirname(d)
            os.makedirs(os.path.dirname(p), exist_ok=True)
            raw = data if isinstance(data, bytes) else data.encode("utf-8")
            with open(p, mode + "b") as fh:
                fh.write(raw)

            def undo():
                if old is not None:
                    with open(p, "wb") as fh:
                        fh.write(old)
                    return
                os.remove(p)
                for x in made:
                    os.rmdir(x)
            return undo

        # L1: a generic module file that names the vendor
        clean = next(f for f in files if f.startswith("apps/core/lumen-ui/src/") and f.endswith(".java") and f not in k["L1"])
        mutant("L1 vendor name in a shared module", lambda: write(clean, "// talks to the XGIMI service\n", "a"), "L1", clean)
        # L1 also reads the path: a generic tool named after the vendor
        mutant("L1 vendor name in a tool's file name", lambda: write("tools/theme/gmpf_probe.py", "pass\n"), "L1",
               "tools/theme/gmpf_probe.py")
        # L2: a model prefix in a generic file name, and a model code in a folder name
        mutant("L2 model prefix in a tool's name", lambda: write("tools/build/z9x_fix.py", "pass\n"), "L2",
               "tools/build/z9x_fix.py")
        mutant("L2 model code in a folder name", lambda: write("tools/theme/g0170/notes.py", "pass\n"), "L2",
               "tools/theme/g0170/")
        mutant("L2 Hb prefix in an app folder", lambda: write("apps/HbClock/README.md", "clock\n"), "L2", "apps/HbClock/")
        # L3: code in the model data
        mutant("L3 a script in a model folder", lambda: write("devices/g0082/image/fix_props.py", "print(1)\n"), "L3",
               "devices/g0082/image/fix_props.py")
        # L4: a model folder without its model's device.conf; a stock codename in a model's conf outside family=
        mutant("L4 model folder without a device.conf", lambda: write("devices/g0999/menu.json", "{}\n"), "L4",
               "devices/g0999/")
        conf = next(f for f in files if f.startswith("devices/g0") and f.endswith("/model.toml") and f not in k["L4"])
        name = next(ln.split("\t")[0] for ln in open(os.path.join(t, "devices/ALIASES.tsv"), encoding="utf-8")
                    if not ln.startswith("#") and "\t" in ln)
        mutant("L4 stock codename in a model's conf", lambda: write(conf, "# was %s\n" % name, "a"), "L4", conf)
        # L5: a byte copy of one app's resource in another app
        src = next(f for f in files if f.startswith("apps/home/res/drawable/") and f.endswith(".xml") and f not in k["L5"])
        dst = "apps/files/res/drawable/" + os.path.basename(src)
        data = open(os.path.join(t, src), "rb").read()
        mutant("L5 byte-identical resource in two apps", lambda: write(dst, data), "L5", dst)
        # L6: an app folder no image model builds
        mutant("L6 app folder built for no model", lambda: write("apps/LumenClock/AndroidManifest.xml", "<manifest/>\n"),
               "L6", "apps/LumenClock/")
        # stale rows: a listed file gone, a listed file cleaned
        gone = k["L3"][0]
        gdata = open(os.path.join(t, gone), "rb").read()

        def rm():
            os.remove(os.path.join(t, gone))
            return lambda: open(os.path.join(t, gone), "wb").write(gdata)
        mutant("stale row: a listed file is gone", rm, "L3", gone, "stale")
        l1 = next(f for f in k["L1"] if f.endswith(".java") and "gmpf" not in f.lower() and "xgimi" not in f.lower())
        ltext = open(os.path.join(t, l1), encoding="utf-8").read()
        mutant("stale row: a listed file no longer names the vendor",
               lambda: write(l1, re.sub(r"(?i)xgimi|gmpf", "vend", ltext)), "L1", l1, "stale")
        # a broken KNOWN file
        kp = "tools/arch/KNOWN_LAYERS.tsv"
        kdata = open(os.path.join(t, kp), encoding="utf-8").read()
        undo = write(kp, kdata + "L9\ttools/x\n")
        rc, out = check(t)
        ok(rc == 1 and "not RULE<TAB>PATH once" in out, "a row of an unknown rule is red")
        undo()
        # known prints exactly the KNOWN rows on the unmutated tree
        r = subprocess.run([sys.executable, "-B", os.path.join(t, "tools/arch/layers.py"), "known", "--root", t],
                           capture_output=True, text=True)
        ok(sorted(ln.split("\t") for ln in r.stdout.splitlines()) == sorted(known_rows(t)), "known prints the KNOWN rows")
    finally:
        shutil.rmtree(t, ignore_errors=True)
    print("layers_test: %s (%d failed)" % ("OK" if not FAILS else "RED", len(FAILS)))
    return 1 if FAILS else 0


if __name__ == "__main__":
    sys.exit(main())
