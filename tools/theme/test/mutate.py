#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of the theme tools: each one breaks one rule of gen_theme.py, scan.py or check_theme.py in a copy of
tools/theme and runs tools/theme/test/theme_test.py against that copy (THEME_DIR); the tests must turn red. The tree is
never edited. Run: python3 -B tools/theme/test/mutate.py   (exit 1 when a mutant survives or no longer applies)"""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
TOOLS = os.path.dirname(HERE)

MUTANTS = [
    # the generator
    ("gen: a text role off the type scale is taken", "gen_theme.py",
     'role_line("Type", name, doc, "ThemeDimen", "int", size, ty["scale"], tnames, True)',
     'role_line("Type", name, doc, "ThemeDimen", "int", size, ty["scale"], tnames, False)'),
    ("gen: a duration off the motion scale is taken", "gen_theme.py",
     'role_line("Motion", name, doc, "ThemeMs", "int", v, mo["ms"], mnames, True)',
     'role_line("Motion", name, doc, "ThemeMs", "int", v, mo["ms"], mnames, False)'),
    ("gen: an unnamed weight is taken", "gen_theme.py",
     '            raise TokenError("Type.%s: weight %r is not a named Weight" % (name, weight))',
     '            wn[weight] = "W%d" % weight'),
    ("gen: alpha rounds down", "gen_theme.py", "f32(f32(a * f32(255.0)) + f32(0.5))", "f32(a * f32(255.0))"),
    ("gen: --check never fails", "gen_theme.py", "            if old != text:\n                print(",
     "            if False:\n                print("),
    ("gen: a role may name any code", "gen_theme.py", r'if not re.match(r"^Grid\.[A-Z_]+$", v["expr"]):',
     "if False:"),
    ("gen: the curves come back into Theme", "gen_theme.py", '    w("package org.lumen.ui.theme;")\n    w("")\n',
     '    w("package org.lumen.ui.theme;")\n    w("")\n    w("import android.view.animation.Interpolator;")\n'),
    # the scanner
    ("gen: DESIGN.md is not written", "gen_theme.py", "        res[DESIGN_MD] = gen_design(tok, f.read())",
     "        pass"),
    ("scan: the waiver is ignored", "scan.py", '        if "// theme:" in line:\n            return\n',
     "        pass\n"),
    ("scan: colours are not counted", "scan.py", '        for m in HEX8.finditer(line):\n                hit("color"',
     '        for m in HEX8.finditer(""):\n                hit("color"'),
    ("scan: 0 and 1 count as values", "scan.py", "        if v in ZERO_ONE:\n            continue\n", ""),
    ("scan: the theme package is scanned", "scan.py", " or rel.startswith(THEME_DIRS)", ""),
    ("scan: no curves", "scan.py", '                    hit(cat, "%s(%s)"', '                    0 and hit(cat, "%s(%s)"'),
    ("scan: annotated parameters are not read", "scan.py", "                if a and a.group(1) in ANNOTATION_CAT:",
     "                if False:"),
    ("scan: xml dimensions are not counted", "scan.py",
     "                                hits.append((cat, norm_num(v) + u, rel, i, text))",
     "                                pass"),
    ("scan: test code is scanned", "scan.py", 'SKIP_DIRS = {"test", ', 'SKIP_DIRS = {'),
    # the ratchet
    ("check: a new raw value passes", "check_theme.py", "        if now > was:", "        if False:"),
    ("check: progress need not be locked in", "check_theme.py", "        elif now < was:", "        elif False:"),
    ("check: strict passes anything", "check_theme.py", "        return 0 if total == 0 else 1", "        return 0"),
    ("check: suggestions miss the design px of dp", "check_theme.py", '(("dp", 2), ("dip", 2), ("sp", 2), ("px", 1))',
     '(("dp", 1), ("dip", 1), ("sp", 1), ("px", 1))'),
]


def main():
    test = os.path.join(HERE, "theme_test.py")
    survived, stale = [], []
    for what, f, old, new in MUTANTS:
        tmp = tempfile.mkdtemp(prefix="theme_mut.")
        try:
            for name in ("gen_theme.py", "scan.py", "check_theme.py"):
                shutil.copy(os.path.join(TOOLS, name), os.path.join(tmp, name))
            p = os.path.join(tmp, f)
            src = open(p, encoding="utf-8").read()
            if src.count(old) != 1:
                stale.append(what)
                print("STALE  %s (the code it breaks moved)" % what)
                continue
            open(p, "w", encoding="utf-8").write(src.replace(old, new))
            env = dict(os.environ, THEME_DIR=tmp, PYTHONDONTWRITEBYTECODE="1")
            r = subprocess.run([sys.executable, "-B", test], env=env, capture_output=True, text=True)
            if r.returncode == 0:
                survived.append(what)
                print("ALIVE  %s" % what)
            else:
                print("killed %s" % what)
        finally:
            shutil.rmtree(tmp)
    n = len(MUTANTS)
    print("%s theme mutants: %d/%d killed%s" % ("ok  " if not survived and not stale else "FAIL",
                                                n - len(survived) - len(stale), n,
                                                (", stale: %d" % len(stale)) if stale else ""))
    return 1 if survived or stale else 0


if __name__ == "__main__":
    sys.exit(main())
