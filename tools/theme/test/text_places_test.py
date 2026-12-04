#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The projector, installer and system places whose text kept its size when the text roles were unified (maintainer
2026-11-29: one value per role where today's values were close). A place whose role is 30 % or more away from today's
size takes a role that fits its purpose and is within 30 %, or keeps today's value as a variant (tokens.json says so).
Each row below names a place (a file and a fragment of its line) and the size it had before the unification; every
Text style on that line must stay within 30 % of it. A second table pins the places whose text tells a state by its
weight (the focused or current row, the mask's active side, a pattern title): the two styles must differ in weight.
Run: python3 -B tools/theme/test/text_places_test.py   (ROOT = the tree, default the repo; mutants: text_places_mutate.py)"""
import json
import os
import re
import sys

ROOT = os.environ.get("TEXT_PLACES_ROOT") or os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))

P = "apps/LumenProjector/core/src/org/lumen/projector/"
X = "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/"
# (file, a fragment of the line, the size of each Text style on that line before the unification, in order)
PLACES = [
    # screensaver clock
    (P + "dream/ClockView.java", "TIME_SIZE = Text.", [200]),
    (P + "dream/ClockView.java", "AMPM_SIZE = Text.", [44]),
    (P + "dream/ClockView.java", "DATE_SIZE = Text.", [34]),
    # zoom, shift, rotation, optical zoom, speaker and lens panels
    (P + "panel/ZoomShiftPanel.java", "R.string.zs_title), Text.", [40]),
    (P + "panel/ZoomShiftPanel.java", "R.string.zoom_wait), Text.", [52]),
    (P + "panel/Play6ZoomShiftPanel.java", "R.string.zs_title), Text.", [40]),
    (P + "panel/Play6ZoomShiftPanel.java", "R.string.zoom_wait), Text.", [52]),
    (P + "panel/RotatePanel.java", "R.string.rot_title), Text.", [40]),
    (P + "panel/RotatePanel.java", "R.string.zoom_wait), Text.", [56]),
    (P + "panel/OpticalZoomPanel.java", "R.string.panel_optical_zoom), Text.", [40]),
    (P + "speaker/SpeakerMode.java", "R.string.p6_spk_title), Text.", [40]),
    (P + "lens/LensMode.java", "TextView title = text(c, Text.", [56]),
    # interface resolution
    (P + "display/UiResPanel.java", "TextView intro = text(ctx, Text.", [38]),
    (P + "display/UiResPanel.java", "TextView fb = text(ctx, Text.", [36]),
    (P + "display/UiResPanel.java", "countdown = text(ctx, Text.", [40]),
    (P + "display/UiResPanel.java", "b.setTextSize(TypedValue.COMPLEX_UNIT_PX, Theme.pxf(c, Text.", [38]),
    (P + "display/UiResPanel.java", "TextView n = text(c, Text.", [40]),
    (P + "display/UiResPanel.java", "TextView now = text(c, Text.", [36]),
    # voice orb
    ("apps/LumenProjector/core/src/org/lumen/projector/voice/OrbView.java", "replyPaint.setTextSize(Text.", [40]),
    # wall colour
    ("apps/core/lumen-wallcolor/src/org/lumen/wallcolor/WallColorWindows.java", "R.string.lumen_wallcolor_title, Theme.Text.", [40]),
    # X50 1.x screens
    (X + "MenuActivity.java", "TextView title = Ui.label(this, titleText, Theme.Text.", [36]),
    (X + "MenuActivity.java", "LinearLayout l = line(titleText, Ui.label(this, \"\", Theme.Text.", [36]),
    (X + "MenuActivity.java", "title.setTypeface(Ui.font(this, has ? Theme.Text.", [36, 36]),
    (X + "LensActivity.java", "R.string.zs_title), Theme.Text.", [44]),
    (X + "LensActivity.java", "R.string.zs_mode_size), Theme.Text.", [40]),
    (X + "FocusActivity.java", "Ui.textSp(title, Theme.Text.", [40]),
    (X + "MoveActivity.java", "R.string.lumen_m_zoom_move), Theme.Text.", [44]),
    (X + "RotateActivity.java", "R.string.rot_title), Theme.Text.", [44]),
    (X + "RotateActivity.java", "angle = Ui.label(this, \"\", Theme.Text.", [60]),
    (X + "LensMemoryActivity.java", "R.string.lumen_m_lens_memory), Theme.Text.", [48]),
    (X + "LensMemoryActivity.java", "current ? Theme.Text.", [40, 40]),
    # eye guard
    ("apps/eyeguard/src/org/lumen/x50/eyeguard/CoverActivity.java", "title.setTextSize(", [44]),
    ("apps/eyeguard/src/org/lumen/x50/eyeguard/NoticeActivity.java", "title.setTextSize(", [40]),
    # updater
    ("apps/core/lumen-updater/src/org/lumen/updater/Ui.java", "BODY = Theme.Text.", [36]),
    ("apps/core/lumen-updater/src/org/lumen/updater/Ui.java", "NOTICE_TITLE = Theme.Text.", [52]),
    ("apps/core/lumen-updater/src/org/lumen/updater/Ui.java", "BUTTON = Theme.Text.", [34]),
    ("apps/core/lumen-updater/src/org/lumen/updater/Ui.java", "ROW = Theme.Text.", [34]),
    ("apps/core/lumen-updater/src/org/lumen/updater/Ui.java", "ROW_VALUE = Theme.Text.", [32]),
    # Lumen Info
    ("support/apps/LumenInfo/src/org/lumen/info/MainActivity.java", "focusable(getString(names[i]), Theme.Text.", [36]),
    ("support/apps/LumenInfo/src/org/lumen/info/MainActivity.java", "text(r.label, Theme.Text.", [32]),
    ("support/apps/LumenInfo/src/org/lumen/info/MainActivity.java", "getString(R.string.na) : r.value, Theme.Text.", [32]),
    ("support/apps/LumenInfo/src/org/lumen/info/MainActivity.java", "focusable(label, Theme.Text.", [32]),
    ("support/apps/LumenInfo/src/org/lumen/info/MainActivity.java", "text(label, Theme.Text.", [34]),
    ("support/apps/LumenInfo/src/org/lumen/info/MainActivity.java", "text(value.get(), Theme.Text.", [34]),
    # Lumen OS Live (the in-Live install)
    ("apps/live-installer/src/org/lumen/dsuinstall/Look.java", "CARD_TITLE = Theme.Text.", [42]),
    ("apps/live-installer/src/org/lumen/dsuinstall/Look.java", "STEP = Theme.Text.", [44]),
    ("apps/live-installer/src/org/lumen/dsuinstall/Look.java", " BODY = Theme.Text.", [38]),
    ("apps/live-installer/src/org/lumen/dsuinstall/Look.java", " LINE = Theme.Text.", [36]),
    ("apps/live-installer/src/org/lumen/dsuinstall/Look.java", "LINE_TITLE = Theme.Text.", [36]),
    ("apps/live-installer/src/org/lumen/dsuinstall/Look.java", "ITEM = Theme.Text.", [34]),
    ("apps/live-installer/src/org/lumen/dsuinstall/Look.java", "SUB = Theme.Text.", [32]),
    ("apps/live-installer/src/org/lumen/dsuinstall/Look.java", "PILL = Theme.Text.", [34]),
    ("apps/live-installer/src/org/lumen/dsuinstall/Look.java", "INFO = Theme.Text.", [40]),
    ("apps/live-installer/src/org/lumen/dsuinstall/Look.java", "BUTTON_TEXT = Theme.Text.", [38]),
    # the two pane page (problem report)
    ("apps/core/lumen-ui/src/org/lumen/ui/page/PaneStyle.java", "FOOT = Theme.Text.", [22]),
    ("apps/core/lumen-ui/src/org/lumen/ui/page/PaneStyle.java", "ROW_TITLE = Theme.Text.", [32, 24]),
    ("apps/core/lumen-ui/src/org/lumen/ui/page/PaneStyle.java", "CODE = Theme.Text.", [24, 92]),
]
# (file, fragment of the stronger text's line, fragment of the plainer text's line): weights must differ that way;
# a fragment may hold the same line twice as "ternary": the first style of a "x ? A : B" is the stronger one
WEIGHTS = [
    (X + "MenuActivity.java", "ternary", "title.setTypeface(Ui.font(this, has ? Theme.Text."),
    (X + "LensMemoryActivity.java", "ternary", "current ? Theme.Text."),
    (X + "SubtitleMaskActivity.java", "textOn.setTypeface(Ui.font(c, Theme.Text.", "Ui.style(c, text, Theme.Text."),
    (X + "ColorUniformityView.java", "c.drawText(title", "Ui.style(c, text, Theme.Text."),
]

# (file, fragment of a title's line, fragment of its text's line): the title is at least as large as its text
HEADS = [
    ("apps/live-installer/src/org/lumen/dsuinstall/Look.java", "LINE_TITLE = Theme.Text.", " LINE = Theme.Text."),
    ("apps/core/lumen-updater/src/org/lumen/updater/Ui.java", "NOTICE_TITLE = Theme.Text.", " BODY = Theme.Text."),
    (X + "LensMemoryActivity.java", "R.string.lumen_m_lens_memory), Theme.Text.", "current ? Theme.Text."),
]

bad = 0


def check(ok, what):
    global bad
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        bad += 1


def styles():
    tok = json.load(open(os.path.join(ROOT, "tools", "theme", "tokens.json"), encoding="utf-8"))
    tx = tok["text"]
    out = {r[0]: (r[1], r[2]) for r in tx["roles"]}
    for v in tx.get("variants", []):
        out[v[0]] = (v[2], v[3])
    return out


def line_of(path, frag, before=0):
    lines = open(os.path.join(ROOT, path), encoding="utf-8").read().split("\n")
    hits = [i for i, l in enumerate(lines) if frag in l]
    if len(hits) != 1:
        return None, "%d lines hold %r" % (len(hits), frag)
    return lines[hits[0] - before], None


S = styles()
NAME = re.compile(r"\bText\.([A-Z][A-Z0-9_]*)\b")
for path, frag, was in PLACES:
    line, err = line_of(path, frag)
    if err:
        check(False, "%s: %s" % (path, err))
        continue
    names = NAME.findall(line or "")
    if len(names) != len(was):
        check(False, "%s: %r names %s, expected %d styles" % (path, frag, names, len(was)))
        continue
    for n, w in zip(names, was):
        if n not in S:
            check(False, "%s: Text.%s is no text role or variant" % (path, n))
            continue
        size = S[n][0]
        check(abs(size - w) < 0.3 * w, "%s: %s Text.%s %d (was %d, %+d %%)" % (
            os.path.basename(path), frag.strip()[:40], n, size, w, round((size - w) * 100.0 / w)))

for path, strong, plain in WEIGHTS:
    if strong == "ternary":
        line, err = line_of(path, plain)
        names = NAME.findall(line or "")
        if err or len(names) != 2:
            check(False, "%s: no two-style ternary at %r" % (path, plain))
            continue
        a, b = names
    else:
        la, ea = line_of(path, strong, 1 if strong.startswith("c.drawText") else 0)
        lb, eb = line_of(path, plain)
        na, nb = NAME.findall(la or ""), NAME.findall(lb or "")
        if ea or eb or not na or not nb:
            check(False, "%s: %s" % (path, ea or eb or "no style at %r / %r" % (strong, plain)))
            continue
        a, b = na[0], nb[0]
    check(a in S and b in S and S[a][1] > S[b][1], "%s: Text.%s (%s) heavier than Text.%s (%s)" % (
        os.path.basename(path), a, S.get(a, ("?", "?"))[1], b, S.get(b, ("?", "?"))[1]))

for path, head, body in HEADS:
    lh, eh = line_of(path, head)
    lb, eb = line_of(path, body)
    nh, nb = NAME.findall(lh or ""), NAME.findall(lb or "")
    if eh or eb or not nh or not nb:
        check(False, "%s: %s" % (path, eh or eb or "no style at %r / %r" % (head, body)))
        continue
    check(S[nh[0]][0] >= S[nb[-1]][0], "%s: title Text.%s %d not smaller than its text Text.%s %d" % (
        os.path.basename(path), nh[0], S[nh[0]][0], nb[-1], S[nb[-1]][0]))

print("text places: %d red" % bad if bad else "text places: GREEN")
sys.exit(1 if bad else 0)
