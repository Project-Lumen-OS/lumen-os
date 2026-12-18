#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""warn_mutate.py: every mutant of the install warning must turn warn_check.py red (0 survivors).

    python3 apps/live-installer/test/warn_mutate.py [APP_DIR]
"""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
ACT = "src/org/lumen/dsuinstall/InstallActivity.java"
EN = "res/values/strings.xml"
RU = "res/values-ru/strings.xml"
MUTANTS = [
    ("ready list without the warning", ACT, "R.string.what_3, R.string.what_dark}", "R.string.what_3}"),
    ("confirmation without the warning", ACT,
     'getString(R.string.confirm_body) + "\\n\\n" + getString(R.string.what_dark)', "getString(R.string.confirm_body)"),
    ("Restart screen without the warning", ACT, "        body(getString(R.string.what_dark));", ""),
    ("Russian text changed", RU, "Не выключайте его.", "Не выключайте."),
    ("English text changed", EN, "Do not switch it off.", "Please wait."),
    ("Russian key gone", RU, 'name="what_dark"', 'name="what_dark_old"'),
]


def run(app):
    return subprocess.run([sys.executable, os.path.join(HERE, "warn_check.py"), app],
                          stdout=subprocess.PIPE, stderr=subprocess.STDOUT).returncode


def main():
    app = sys.argv[1] if len(sys.argv) > 1 else os.path.dirname(HERE)
    if run(app) != 0:
        print("warn_mutate: the base is red")
        return 1
    survivors = 0
    for name, rel, old, new in MUTANTS:
        with tempfile.TemporaryDirectory() as t:
            dst = os.path.join(t, "app")
            shutil.copytree(app, dst, ignore=shutil.ignore_patterns("test", "image"))
            p = os.path.join(dst, rel)
            s = open(p, encoding="utf-8").read()
            if s.count(old) != 1:
                print("MUTANT NOT APPLIED " + name)
                survivors += 1
                continue
            open(p, "w", encoding="utf-8").write(s.replace(old, new))
            killed = run(dst) != 0
            print(("killed   " if killed else "SURVIVED ") + name)
            survivors += 0 if killed else 1
    print("warn_mutate: %d/%d killed" % (len(MUTANTS) - survivors, len(MUTANTS)))
    return 1 if survivors else 0


if __name__ == "__main__":
    sys.exit(main())
