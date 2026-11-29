#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of places_test.py: each puts one place back on the role that moved it by 30 % or more (the first unified
tree, 3bbae2b88) in a scratch copy of the place's file and tokens.json, or drops a kept variant's value; the test must
turn red. The tree is never edited. Run: python3 -B tools/theme/test/places_mutate.py"""
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import places_test as pt  # noqa: E402

# the role each place had in the first unified tree, in the order of places_test.PLACES
JUMPED = ["TITLE", "LABEL", "MENU_VALUE", "MENU_LABEL", "MENU_LABEL", "MENU_VALUE", "MENU_VALUE", "MENU_TITLE",
          "MENU_LABEL", "MENU_VALUE", "MENU_TITLE", "MENU_BODY", "MENU_CHIP", "MENU_HINT", "MENU_BODY", "MENU_LABEL",
          "MENU_LABEL", "MENU_LABEL", "MENU_LABEL", "MENU_TITLE"]


def run(root):
    env = dict(os.environ, PLACES_ROOT=root, PYTHONDONTWRITEBYTECODE="1")
    return subprocess.run([sys.executable, "-B", os.path.join(HERE, "places_test.py")], env=env,
                          capture_output=True, text=True).returncode


def scratch():
    tmp = tempfile.mkdtemp(prefix="places_mut.")
    for f in {p[0] for p in pt.PLACES} | {"tools/theme/tokens.json"}:
        os.makedirs(os.path.dirname(os.path.join(tmp, f)), exist_ok=True)
        shutil.copy(os.path.join(pt.ROOT, f), os.path.join(tmp, f))
    return tmp


def main():
    if len(JUMPED) != len(pt.PLACES):
        print("FAIL places_mutate: %d jumped roles for %d places" % (len(JUMPED), len(pt.PLACES)))
        return 1
    tmp = scratch()
    try:
        if run(tmp) != 0:
            print("FAIL unmutated copy is red")
            return 1
    finally:
        shutil.rmtree(tmp)
    mutants = [("%s back on Text.%s" % (what, j), f, pat, j) for (f, pat, _, what), j in zip(pt.PLACES, JUMPED)]
    mutants.append(("the remote buttons row variant folded onto LABEL", "tools/theme/tokens.json", None, None))
    alive = 0
    for what, f, pat, role in mutants:
        tmp = scratch()
        try:
            p = os.path.join(tmp, f)
            src = open(p, encoding="utf-8").read()
            if pat is None:
                t = json.loads(src)
                for v in t["text"]["variants"]:
                    if v[0] == "LABEL_KEYS":
                        v[2], v[3] = 22, 600
                out = json.dumps(t)
            else:
                lines = src.split("\n")
                for i, ln in enumerate(lines):
                    m = re.search(pat, ln)
                    if m:
                        lines[i] = ln[:m.start(1)] + role + ln[m.end(1):]
                out = "\n".join(lines)
            if out == src:
                print("STALE  %s" % what)
                alive += 1
                continue
            open(p, "w", encoding="utf-8").write(out)
            if run(tmp) == 0:
                print("ALIVE  %s" % what)
                alive += 1
            else:
                print("killed %s" % what)
        finally:
            shutil.rmtree(tmp)
    print("%s places mutants: %d/%d killed" % ("ok  " if not alive else "FAIL", len(mutants) - alive, len(mutants)))
    return 1 if alive else 0


if __name__ == "__main__":
    sys.exit(main())
