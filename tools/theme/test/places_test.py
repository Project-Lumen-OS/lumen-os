#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Places whose text one value per role would have moved by 30 % or more: each keeps a role (or a kept variant) near
the size it had before the roles were unified (integ 751d08bd1). A move that big means the place had been given a role
picked for another purpose: it takes the role of its own purpose near its size instead (theme sweep, 2026-11-30).

Each row: the file, a pattern matching exactly one line of it with the role as its group, the size before (design px)
and what the place is. The role's size comes from tokens.json (roles and variants).
Run: python3 -B tools/theme/test/places_test.py   (PLACES_ROOT = another tree, for the mutants of places_mutate.py)
"""
import json
import os
import re
import sys

ROOT = os.environ.get("PLACES_ROOT") or os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
LIMIT = 0.30
R = r"(?:Theme\.)?Text\.([A-Z][A-Z0-9_]*)"

MENU = "apps/core/lumen-menu/src/org/lumen/projector/panel/"
PLACES = [
    # (file, line pattern with the role as group 1, size before, the place)
    ("apps/core/lumen-remote/src/org/lumen/remote/keys/KeyBindView.java",
     r"center\(c, env\.text\(KeyText\.PRESS\), 760, " + R, 52, "remote buttons: the capture page's prompt"),
    ("apps/core/lumen-remote/src/org/lumen/remote/keys/KeyBindView.java",
     r"drawLabel\(c, fit\(r\.label, right - valueW - TEXT, " + R, 34, "remote buttons: a row's name"),
    (MENU + "GmView.java", r"tShift = paint\(c, " + R, 32, "game menu: the screen shift hint (stock 32 px)"),
    (MENU + "GmView.java", r"tTitle = paint\(c, " + R, 17, "game menu: a tile title"),
    (MENU + "GmView.java", r"for \(float size = lines == 2 \? " + R + r"\.size", 17,
     "game menu: a two-line tile title's start size"),
    (MENU + "GmOverlays.java", r"big = GmView\.paint\(app, " + R, 30, "game menu: the frame counter's digits"),
    ("apps/core/lumen-signal/src/org/lumen/signal/SignalWindow.java", r"CARD_BIG = " + R, 30,
     "signal card: its big line"),
    ("apps/core/lumen-signal/src/org/lumen/signal/OverlayWindow.java", r"HINT = Theme\.Text\.\w+, TITLE = " + R, 26,
     "signal and sensors sheets: the title"),
    ("apps/core/lumen-signal/src/org/lumen/signal/OverlayWindow.java", r"^\s+LABEL = " + R, 17,
     "signal and sensors sheets: a row's name, the port line, the popup row"),
    (MENU + "AdjustStrip.java", r"value = QpdStyle\.text\(c, " + R, 30, "adjust strip: the value next to its title"),
    (MENU + "TextEditActivity.java", r"TextView title = text\(" + R, 22, "text edit card: the field's name"),
    (MENU + "TextEditActivity.java", r"edit\.setTextSize\(TypedValue\.COMPLEX_UNIT_PX, Ui\.pxf\(this, " + R, 28,
     "text edit card: the typed text"),
    ("apps/LumenProjector/core/src/org/lumen/projector/game/PlayCueView.java", r"CHIP_SIZE = " + R, 22,
     "play cue: its chip"),
    (MENU + "CornerView.java", r"keys = QpdStyle\.text\(c, " + R, 22, "corner view: the key hint"),
    ("apps/core/lumen-source/src/org/lumen/source/SourceOsd.java",
     r"text\.setTextSize\(TypedValue\.COMPLEX_UNIT_PX, d\(" + R, 26, "source card: its line"),
    (MENU + "QuickEditSheet.java", r"tp = QpdStyle\.text\(c, style == PILL \? " + R, 18,
     "quick editor: the pill button (Restore)"),
    (MENU + "QuickEditSheet.java", r"!small \? Theme\.Text\.\w+ : info \? Theme\.Text\.\w+ : " + R, 16,
     "quick editor: a group of the catalogue"),
    (MENU + "QuickEditSheet.java", r"!small \? Theme\.Text\.\w+ : info \? " + R, 16, "quick editor: a note"),
    (MENU + "QpdSliderRow.java", r"nameP = QpdStyle\.text\(c, " + R, 18, "quick menu: a slider's name"),
    (MENU + "QpdTip.java", r"titleP = QpdStyle\.text\(c, " + R, 24, "quick menu: a tip's title"),
]


def sizes(root):
    t = json.load(open(os.path.join(root, "tools", "theme", "tokens.json"), encoding="utf-8"))["text"]
    out = {r[0]: r[1] for r in t["roles"]}                  # [name, size, weight, use]
    out.update({v[0]: v[2] for v in t["variants"]})         # [name, role, size, weight, place]
    return out


def main():
    size = sizes(ROOT)
    bad = 0
    for f, pat, before, what in PLACES:
        lines = open(os.path.join(ROOT, f), encoding="utf-8").read().splitlines()
        hits = [m for m in (re.search(pat, ln) for ln in lines) if m]
        if len(hits) != 1:
            print("FAIL %s: %d lines match %r in %s (the place moved: update this table)" % (what, len(hits), pat, f))
            bad += 1
            continue
        role = hits[0].group(1)
        if role not in size:
            print("FAIL %s: Text.%s is no role or variant of tokens.json" % (what, role))
            bad += 1
            continue
        move = abs(size[role] - before) / float(before)
        if move >= LIMIT:
            print("FAIL %s: Text.%s is %s px, %d px before: %+.0f %% (a role of its own purpose near its size)"
                  % (what, role, size[role], before, 100 * (size[role] - before) / float(before)))
            bad += 1
    print("%s places: %d of %d keep a role near their size" % ("ok  " if not bad else "FAIL", len(PLACES) - bad,
                                                                  len(PLACES)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
