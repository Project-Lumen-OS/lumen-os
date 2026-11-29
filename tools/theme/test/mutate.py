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
    # the step check
    ("check: a step outside the theme passes", "check_theme.py", "    if st and not a.update:", "    if False:"),
    ("check: a waiver does not keep a step out", "scan.py", '            if "// theme:" in line:\n                continue\n            for kind, rx in STEP_KINDS:',
     '            for kind, rx in STEP_KINDS:'),
    ("check: Weight steps pass", "scan.py", r'|Weight\.[A-Z][A-Z0-9_]*)', ')'),
    ("check: Space steps pass", "scan.py", r'    ("space", re.compile(_Q + r"Space\.S\d[\d_]*\b")),', ""),
    ("check: Radius steps pass", "scan.py", r'    ("radius", re.compile(_Q + r"Radius\.R\d[\d_]*\b")),', ""),
    ("check: Alpha steps pass", "scan.py", r'(?:Alpha\.A\d\d|Color', r'(?:Color'),
    ("check: the white / black ladder steps pass", "scan.py", r'|Color\.(?:WHITE|BLACK)_A\d\d)', ')'),
    ("check: a fully qualified step passes", "scan.py", r'(?:org\.lumen\.ui\.theme\.)?(?:Theme\.)?"', r'(?:Theme\.)?"'),
    ("gen: a dimension variant equal to its role is taken", "gen_theme.py",
     "        if not ex and abs(float(val) - float(roles[role])) < 1e-9:", "        if False:"),
    ("gen: a dimension variant may take any name", "gen_theme.py",
     '        if name[:len(role) + 1] != role + "_":', '        if False:'),
    ("gen: a dimension variant of no role is taken", "gen_theme.py",
     '        if role not in roles:\n            raise TokenError("%s.%s: no role %s" % (cls,', '        if False:\n            raise TokenError("%s.%s: no role %s" % (cls,'),
    ("gen: --unify leaves the dimension variants as they are", "gen_theme.py",
     "        if unifies(tok, key) and not ex:", "        if False and not ex:"),
    ("gen: --unify folds the exact places too", "gen_theme.py", "        if unifies(tok, key) and not ex:", "        if unifies(tok, key):"),
    ("gen: --unify of spacing folds the text too", "gen_theme.py",
     '    unify = unify is True or (bool(unify) and unifies(dict(tok, _unify=unify), "text"))', '    unify = bool(unify)'),
    ("gen: an exact place may not equal its role", "gen_theme.py", "    return any((\"_%s_\" % e) in \"_%s_\" % name for e in exact)", "    return False"),
    ("gen: a variant takes the Java type of its unified value", "gen_theme.py",
     "    kind = dim_kind(key, typed)", "    kind = dim_kind(key, val)"),
    ("gen: a named ladder is not written", "gen_theme.py", "    for base, name, a in lad_named:", "    for base, name, a in []:"),
    ("check: suggestions name the steps of role only kinds", "check_theme.py",
     "    for key, cls, cat in ROLE_ONLY:", "    for key, cls, cat in ():"),
    # the generator
    ("gen: a text role off the type scale is taken", "gen_theme.py",
     '        if size not in ty["scale"]:\n            raise TokenError("Text.%s: size %r is not on the Type scale"',
     '        if False:\n            raise TokenError("Text.%s: size %r is not on the Type scale"'),
    ("gen: a text variant equal to its role is taken", "gen_theme.py",
     "        if st.key() == roles[role].key():", "        if False:"),
    ("gen: a text variant may take any name", "gen_theme.py",
     '        if not name.startswith(role + "_"):', "        if False:"),
    ("gen: a text line height off its steps is taken", "gen_theme.py",
     '        if self.line and self.line not in ty.get("lines", []):', "        if False:"),
    ("gen: --unify leaves the variants as they are", "gen_theme.py",
     "        if unify and not role.startswith", "        if False and not role.startswith"),
    ("gen: --unify folds the stock parity roles too", "gen_theme.py",
     "        if unify and not role.startswith(tuple(tx.get(\"exact\", []))):", "        if unify:"),
    ("gen: a duration off the motion scale is taken", "gen_theme.py",
     'role_line("Motion", name, doc, "ThemeMs", "int", v, mo["ms"], mnames, True)',
     'role_line("Motion", name, doc, "ThemeMs", "int", v, mo["ms"], mnames, False)'),
    ("gen: an unnamed weight is taken", "gen_theme.py",
     '            raise TokenError("Text.%s: weight %r is not a named Weight" % (name, weight))',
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
    ("scan: the theme package's own API is not read", "scan.py",
     '    return out + [r for r in files(root) if r.endswith(".java")]',
     '    return [r for r in files(root) if r.endswith(".java")]'),
    ("scan: a *_MS name counts as spacing", "scan.py", 'r"^(?!.*_MS$)(.*_)?(PAD', 'r"^(.*_)?(PAD'),
    ("scan: a key guard counts as motion", "scan.py", 'r"(?!(.*_)?(GUARD|COMMIT|LOST|GAP|KEY|AUDIO|SOUND)(_|$))"',
     'r""'),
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
    ("gen: an app dimension is written in design px", "gen_theme.py", 'return "dimen", "", "%g%s" % (v / 2.0, ',
     'return "dimen", "", "%g%s" % (v, '),
    ("gen: an app value may name no token", "gen_theme.py", '        raise TokenError("xml value %r: no such token" % ref)',
     '        return "0dp"'),
    ("scan: a generated resource file is scanned", "scan.py", "        if rel not in gen:\n", "        if True:\n"),
    ("gen: a px value is written in dp", "gen_theme.py", 'return "dimen", "", "%gpx" % v', 'return "dimen", "", "%gpx" % (v / 2.0)'),
    ("gen: the alpha after @ is ignored", "gen_theme.py", "            v = (java_round_alpha(alpha) << 24) | (v & 0xFFFFFF)",
     "            pass"),
    ("gen: a float may name any token", "gen_theme.py",
     '        if not (ref.startswith("Alpha.") or re.match(r"^Type\\.(L|TRACK)\\d", ref)):', "        if False:"),
    ("gen: a copy is not written", "gen_theme.py", '            res[copy] = res[out["path"]]', "            pass"),
    ("gen: a face is a text to translate", "gen_theme.py", """NOT_TEXT = ' translatable="false"'""", "NOT_TEXT = ''"),
    ("gen: a face is not written", "gen_theme.py",
     '        o.L.append("        public static final String %s = \\"%s\\";" % (name, face))', "        pass"),
    ("scan: a copy of an output is scanned", "scan.py", 'for p in [o["path"]] + o.get("copies", [])}', 'for p in [o["path"]]}'),
    # the ratchet
    ("check: a new raw value passes", "check_theme.py", "        if now > was:", "        if False:"),
    ("check: progress need not be locked in", "check_theme.py", "        elif now < was:", "        elif False:"),
    ("check: strict passes anything", "check_theme.py", "        return 0 if left == 0 else 1", "        return 0"),
    ("check: strict leaves out every app", "check_theme.py",
     "    return next((why for pre, why in STRICT_EXEMPT.items() if f.startswith(pre)), None)",
     "    return \"any\""),
    ("check: strict counts the exempt app", "check_theme.py",
     "    return next((why for pre, why in STRICT_EXEMPT.items() if f.startswith(pre)), None)",
     "    return None"),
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
