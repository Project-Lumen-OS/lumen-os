#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of text_places_test.py: each one puts one place back on the style the unification gave it (a kept variant
on its role, a re-assigned place on the role it had, a stronger weight on the plain one) in a scratch copy of the
files the test reads, then runs the test there (TEXT_PLACES_ROOT); it must turn red. The tree is never edited.
Run: python3 -B tools/theme/test/text_places_mutate.py   (exit 1 when a mutant survives or no longer applies)"""
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
sys.dont_write_bytecode = True
sys.path.insert(0, HERE)
os.environ["TEXT_PLACES_ROOT"] = ROOT

# the tables only: read them from the source, never run the test's checks here
src = open(os.path.join(HERE, "text_places_test.py"), encoding="utf-8").read()
ns = {"__file__": os.path.join(HERE, "text_places_test.py")}
exec(src[:src.index("\nbad = 0")], ns)
PLACES, WEIGHTS, HEADS = ns["PLACES"], ns["WEIGHTS"], ns["HEADS"]

# places that took another role instead of a variant: the role the unification had given them
UNIFIED = {"CLOCK": "DISPLAY", "DISPLAY": "VALUE", "HEADLINE": "VALUE", "CHIP": "CAPTION", "BODY_STRONG": "BODY"}

tok = json.load(open(os.path.join(ROOT, "tools", "theme", "tokens.json"), encoding="utf-8"))
role_of = {v[0]: v[1] for v in tok["text"]["variants"]}
size = {r[0]: r[1] for r in tok["text"]["roles"]}
size.update({v[0]: v[2] for v in tok["text"]["variants"]})
NAME = re.compile(r"\bText\.([A-Z][A-Z0-9_]*)\b")

mutants = []
for path, frag, was in PLACES:
    line = next(l for l in open(os.path.join(ROOT, path), encoding="utf-8").read().split("\n") if frag in l)
    for n, w in zip(NAME.findall(line), was):
        to = role_of.get(n) or UNIFIED.get(n)
        if not to and n == "CAPTION" and frag.startswith("FOOT"):
            to = "HINT"
        if to and abs(size[to] - w) >= 0.3 * w:
            mutants.append(("%s %s -> %s" % (os.path.basename(path), n, to), path, line,
                            line.replace("Text." + n, "Text." + to, 1)))
for path, strong, plain in WEIGHTS:
    lines = open(os.path.join(ROOT, path), encoding="utf-8").read().split("\n")
    if strong == "ternary":
        line = next(l for l in lines if plain in l)
        a, b = NAME.findall(line)[:2]
        mutants.append(("%s ternary %s -> %s" % (os.path.basename(path), a, b), path, line,
                        line.replace("Text." + a, "Text." + b, 1)))
    else:
        i = next(k for k, l in enumerate(lines) if strong in l) - (1 if strong.startswith("c.drawText") else 0)
        a = NAME.findall(lines[i])[0]
        b = NAME.findall(next(l for l in lines if plain in l))[0]
        mutants.append(("%s weight %s -> %s" % (os.path.basename(path), a, b), path, lines[i],
                        lines[i].replace("Text." + a, "Text." + b, 1)))

for path, head, body in HEADS:
    lines = open(os.path.join(ROOT, path), encoding="utf-8").read().split("\n")
    lh = next(l for l in lines if head in l)
    n = NAME.findall(lh)[0]
    to = role_of.get(n)
    lb = next(l for l in lines if body in l)
    if to and size[to] < size[NAME.findall(lb)[-1]]:
        mutants.append(("%s title %s -> %s" % (os.path.basename(path), n, to), path, lh, lh.replace("Text." + n, "Text." + to, 1)))
files = sorted({p for p, _, _ in PLACES} | {p for p, _, _ in WEIGHTS} | {p for p, _, _ in HEADS} | {"tools/theme/tokens.json"})
bad = 0
tmp = tempfile.mkdtemp(prefix="text_places_mut_")
try:
    def fresh():
        for f in files:
            d = os.path.join(tmp, f)
            os.makedirs(os.path.dirname(d), exist_ok=True)
            shutil.copyfile(os.path.join(ROOT, f), d)

    def run():
        env = dict(os.environ, TEXT_PLACES_ROOT=tmp)
        return subprocess.run([sys.executable, "-B", os.path.join(HERE, "text_places_test.py")], env=env,
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT).returncode

    fresh()
    if run() != 0:
        print("FAIL unmutated copy is red")
        sys.exit(1)
    for name, path, a, b in mutants:
        fresh()
        p = os.path.join(tmp, path)
        s = open(p, encoding="utf-8").read()
        if a == b or s.count(a) < 1:
            print("STALE " + name)
            bad += 1
            continue
        open(p, "w", encoding="utf-8").write(s.replace(a, b, 1))
        rc = run()
        print(("killed " if rc else "ALIVE  ") + name)
        bad += 0 if rc else 1
finally:
    shutil.rmtree(tmp, ignore_errors=True)
print("text places mutants: %d, %s" % (len(mutants), "all killed" if not bad else "%d alive or stale" % bad))
sys.exit(1 if bad else 0)
