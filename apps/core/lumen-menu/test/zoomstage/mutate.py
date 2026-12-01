#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of the zoom and shift screen: each must turn ZoomScaleTest, ZoomStageTest, zoom_wiring.py, the HB beta6
wiring or the screens suite (the pad drawn offscreen) red. Works on a scratch copy of the files it needs, never in place.
  python3 apps/core/lumen-menu/test/zoomstage/mutate.py"""
import os, shutil, subprocess, sys, tempfile

G = os.path.abspath(os.path.join(os.path.dirname(__file__), *[".."] * 5))
MN = "apps/core/lumen-menu/src/org/lumen/menu/"
MP = "apps/core/lumen-menu/src/org/lumen/projector/panel/"
CP = "apps/LumenProjector/core/src/org/lumen/projector/panel/"
OZ = CP + "OpticalZoomPanel.java"
GB = "apps/core/lumen-gmpf/src/org/lumen/projector/hal/GmpfBase.java"
Z9 = "apps/LumenProjector/vendor/xgimi/hidl-gmpf/src/org/lumen/projector/Family.java"
HB = "apps/LumenProjector/vendor/xgimi/aidl-gmpf/src/org/lumen/projector/Family.java"
RU = "apps/core/lumen-common-strings/res/values-ru/lumen_strings.xml"
MUTANTS = [
    # ZoomScale: the digital tail
    ("scale: no digital positions", CP + "ZoomScale.java", "public int last() { return limit + max + digital; }", "public int last() { return limit + max; }"),
    ("scale: optical end counted digital", CP + "ZoomScale.java", "return progress > opticalLast() && progress <= last();", "return progress >= opticalLast() && progress <= last();"),
    ("scale: digital progress off by one", CP + "ZoomScale.java", "return opticalLast() + digital116;", "return opticalLast() + digital116 - 1;"),
    ("scale: bigger from digital 1 is optical", CP + "ZoomScale.java", "dir > 0 ? progress >= opticalLast() : progress > opticalLast();", "progress > opticalLast();"),
    ("scale: digital move not a neighbour", CP + "ZoomScale.java", "return new int[] {DIGITAL, progress - opticalLast() + dir};", "return new int[] {DIGITAL, progress - opticalLast()};"),
    ("scale: digital away from the lens end", CP + "ZoomScale.java", "digital116 > digital || cur98 != max ||", "digital116 > digital ||"),
    ("scale: refused digital end drops a lens step", CP + "ZoomScale.java", "if (dir > 0 && progress == last() - 1 && digital > 0) { digital--; return true; }\n", ""),
    ("scale: digital unbounded", CP + "ZoomScale.java", "digital117 <= MAX_DIGITAL ?", "digital117 <= 1000 ?"),
    # ZoomDial
    ("dial: 5 degrees a lens step without ratios", MN + "ZoomDial.java", "STEP_DEG = 6f", "STEP_DEG = 5f"),
    ("dial: digital as wide as lens steps", MN + "ZoomDial.java", "DIGITAL_DEG = 2f", "DIGITAL_DEG = 6f"),
    ("dial: 10 degrees per 0.05x", MN + "ZoomDial.java", "RATIO_DEG = 12f", "RATIO_DEG = 10f"),
    ("dial: limit part as wide as a lens step", MN + "ZoomDial.java", "Math.max(0, limitRatio - endRatio) * RATIO_DEG / RATIO_STEP / limit", "lensDeg"),
    ("dial: no fade at the bottom", MN + "ZoomDial.java", "return 1f + Math.min(0f, (float) Math.cos(Math.toRadians(screenDeg)));", "return 1f;"),
    ("dial: half the gap a frame", MN + "ZoomDial.java", "float next = now + gap * 0.1f;", "float next = now + gap * 0.5f;"),
    ("dial: grey rest bright", MN + "ZoomDial.java", "return tick[1] != GREY && tick[1] != GREY_LONG;", "return true;"),
    ("dial: a tick on 360", MN + "ZoomDial.java", "end + (i + 1) * REST_DEG < 360f - REST_DEG / 2;", "end + (i + 1) * REST_DEG <= 360f;"),
    ("dial: no fine ticks", MN + "ZoomDial.java", "i % per == 0 || i == n ? MAJOR : FINE", "MAJOR"),
    ("dial: grey all short", MN + "ZoomDial.java", "i % 10 == 0 ? GREY_LONG : GREY", "GREY"),
    ("dial: labels upside down (1.0x first)", MN + "ZoomDial.java", "out[i] = endRatio - i * RATIO_STEP;", "out[i] = RATIO_START + i * RATIO_STEP;"),
    ("dial: label at the limit start", MN + "ZoomDial.java", "return angle(limit) + (endRatio - ratio100) * RATIO_DEG / RATIO_STEP;", "return (endRatio - ratio100) * RATIO_DEG / RATIO_STEP;"),
    ("dial: stock clamp lost", MN + "ZoomDial.java", "if (raw <= RATIO_START) return 125;", "if (raw <= 0) return 125;"),
    ("dial: label in two decimals", MN + "ZoomDial.java", "cents % 10 == 0 ? String.valueOf(cents / 10)", "false ? String.valueOf(cents / 10)"),
    ("dial view: labels not drawn", MP + "ZoomDialView.java", "            c.drawText(ZoomDial.label(r), cx, cy - rb, text);\n", ""),
    # PictureSpot
    ("spot: crossed corners taken", MN + "PictureSpot.java", "if (!convex(n) || area(n) < MIN_FILL)", "if (area(n) < MIN_FILL)"),
    ("spot: a refused check is a way", MN + "PictureSpot.java", "(up == 0 ? UP : 0)", "(up != -1 ? UP : 0)"),
    ("spot: half the panel is full", MN + "PictureSpot.java", "FULL = 0.995f", "FULL = 0.5f"),
    ("spot: corners outside the panel taken", MN + "PictureSpot.java", "corners[i] < 0 || corners[i] > lim", "corners[i] < 0 || corners[i] > lim + 10"),
    ("spot: ways not masked", MN + "PictureSpot.java", "this.ways = ways & ALL;", "this.ways = ways;"),
    # the families
    ("Z9X: no digital tail", Z9, "public static final boolean ZOOM_DIGITAL = true;", "public static final boolean ZOOM_DIGITAL = false;"),
    ("HB: digital tail on", HB, "public static final boolean ZOOM_DIGITAL = false;", "public static final boolean ZOOM_DIGITAL = true;"),
    # the optical zoom panel
    ("panel: digital step on the lens", OZ, "digitalMove ? g.setDigitalZoomStep(mv[1]) : g.setOpticalZoomStep(mv[1])", "digitalMove ? g.setOpticalZoomStep(mv[1]) : g.setOpticalZoomStep(mv[1])"),
    ("panel: digital not gated", OZ, "        if (!Family.ZOOM_DIGITAL) return 0;\n", ""),
    ("panel: stray digital kept", OZ, "if (z[2] != 0 && z[1] != max) {", "if (false) {"),
    ("panel: digital at the lens end walked back", OZ, "if (z[2] != 0 && z[1] != max) {", "if (z[2] != 0) {"),
    ("panel: reset leaves the digital zoom", OZ, '            if (dig > 0) Log.i(TAG, "MENU zoom reset: digital " + dig + " -> " + g.digitalZoomHome(dig));\n', ""),
    ("gmpf: digital home jumps", GB, "int r = setDigitalZoomStep(d - 1);", "int r = setDigitalZoomStep(0);"),
    ("gmpf: digital home loops on a refusal", GB, "if (r != 0 || now >= d) {", "if (now > d) {"),
    ("panel: pad stale after a shift", OZ, "final PictureSpot spot = noted(Family.zoomPicture(g, TAG));   // stock", "final PictureSpot spot = null;   // stock"),
    ("panel: pad stale after a digital step", OZ, "final PictureSpot spot = Family.ZOOM_SHIFT && digitalMove ? noted(Family.zoomPicture(g, TAG)) : null;", "final PictureSpot spot = null;"),
    ("panel: shift moves without the check", OZ, "int r = check == 0 ? g.shiftPicture(d, false) : check;", "int r = g.shiftPicture(d, false);"),
    ("gmpf: the check moves", GB, "r[i] = shiftPicture(ways[i], true);", "r[i] = shiftPicture(ways[i], false);"),
    ("gmpf: one way checked", GB, "{ShiftDir.UP, ShiftDir.DOWN, ShiftDir.LEFT, ShiftDir.RIGHT}", "{ShiftDir.UP, ShiftDir.UP, ShiftDir.LEFT, ShiftDir.RIGHT}"),
    ("gmpf: a failed check is a way", GB, "r[i] = -2;", "r[i] = 0;"),
    ("Z9X picture: corners crossed", Z9, "k.x(KstPoint.BR), k.y(KstPoint.BR), k.x(KstPoint.BL), k.y(KstPoint.BL)}", "k.x(KstPoint.BL), k.y(KstPoint.BL), k.x(KstPoint.BR), k.y(KstPoint.BR)}"),
    ("Z9X picture: ways ignored", Z9, "PictureSpot.ways(w[0], w[1], w[2], w[3])", "PictureSpot.ALL"),
    ("panel: no tabs on the Z9X", OZ, "stage = new ZoomStage(c, Family.ZOOM_SHIFT);", "stage = new ZoomStage(c, false);"),
    ("panel: digital part not named", OZ, "stage.zoom(p, last, sc.isDigital(p));", "stage.zoom(p, last, false);"),
    ("panel: ratios not passed", OZ, "stage.scale(sc.limit(), sc.opticalLast(), last, endRatio, limitRatio);", "stage.scale(sc.limit(), sc.opticalLast(), last, 0, 0);"),
    ("panel: limit ratio read without limit positions", OZ, "lr = limitTotal > 0 ? g.getZoomLimitRatio() : end;", "lr = g.getZoomLimitRatio();"),
    ("panel: raw ratio taken", OZ, "endRatio = ZoomDial.ratio(end);", "endRatio = end;"),
    ("gmpf: end ratio read with the limit mode", GB, "private static final int ZOOM_END_RATIO = 11;", "private static final int ZOOM_END_RATIO = 13;"),
    ("hal callers: any zoomControl mode", "apps/check_hal_callers.py", "{153: {(5, 10), (11, 10), (12, 10), (13, 10)}", "{153: {(5, 10), (11, 10), (12, 10), (13, 10), (3, 10)}"),
    ("panel: page not shown", OZ, "        stage.page(shiftMode);\n", ""),
    # the stage
    ("stage: other page whole", MP + "ZoomStage.java", "OTHER_PAGE = 0.4f", "OTHER_PAGE = 1f"),
    ("stage: Position arrows from the size", MP + "ZoomStage.java", "arrows.set(PictureSpot.ALL, spot.ways())", "arrows.set(PictureSpot.ALL, sizeWays)"),
    ("stage: Size arrows swapped", MP + "ZoomStage.java", "(progress < last ? PictureSpot.LEFT : 0) | (progress > 0 ? PictureSpot.RIGHT : 0)", "(progress < last ? PictureSpot.RIGHT : 0) | (progress > 0 ? PictureSpot.LEFT : 0)"),
    ("stage: always the optical name", MP + "ZoomStage.java", ": digital ? R.string.lumen_digital_zoom : R.string.lumen_optical_zoom", ": R.string.lumen_optical_zoom"),
    ("stage: Position titled Digital zoom", MP + "ZoomStage.java", "position ? R.string.lumen_digital_shift", "position ? R.string.lumen_digital_zoom"),
    ("stage: lossless line on the digital part", MP + "ZoomStage.java", "boolean lossless = !position && !digital;", "boolean lossless = !position;"),
    ("stage: hold OK hint on the HB", MP + "ZoomStage.java", "guide.set(new int[] {arrowsKey, KeyCap.OK, KeyCap.MENU}, new CharSequence[] {arrowsWord, chart, reset});", "guide.set(new int[] {KeyCap.HOLD_OK, arrowsKey, KeyCap.OK, KeyCap.MENU}, new CharSequence[] {chart, arrowsWord, chart, reset});"),
    ("stage: Position shows the left / right cap", MP + "ZoomStage.java", "int arrowsKey = position ? KeyCap.ARROWS : KeyCap.LEFT_RIGHT;", "int arrowsKey = KeyCap.LEFT_RIGHT;"),
    ("stage: guide stale after a page change", MP + "ZoomStage.java", "        showTitle(true);\n        showGuide();\n", "        showTitle(true);\n"),
    ("guide: mirrored by hand (left margins)", MP + "KeyGuide.java", "if (i > 0) il.setMarginStart(Theme.px(c, BETWEEN));", "if (i > 0) il.leftMargin = Theme.px(c, BETWEEN);"),
    ("stage: pad on the HB", MP + "ZoomStage.java", "        pad.setVisibility(hasPosition ? VISIBLE : GONE);", ""),
    ("stage: dial jumps", MP + "ZoomStage.java", "dial.show(progress, shown);", "dial.show(progress, false);"),
    # the pad (ShiftRangeView PICTURE), drawn offscreen by test/screens
    ("pad: a new read jumps", MP + "ShiftRangeView.java", "float e = 1f - (1f - t) * (1f - t);", "float e = 1f;"),
    ("pad: digital frame blue", MP + "ShiftRangeView.java", "line.setColor(digital ? DIGITAL_EDGE : QpdStyle.ACCENT);", "line.setColor(QpdStyle.ACCENT);"),
    ("pad: corners ignored", MP + "ShiftRangeView.java", "if (!p.known()) return new float[] {0, 0, 1, 0, 1, 1, 0, 1};", "if (p != null) return new float[] {0, 0, 1, 0, 1, 1, 0, 1};"),
    ("pad: right arrow never spent", MP + "ShiftRangeView.java", "arrow(c, m + d, m, 1, 0, a, !spot.can(PictureSpot.RIGHT));", "arrow(c, m + d, m, 1, 0, a, false);"),
    ("pad: redraws forever", MP + "ShiftRangeView.java", "if (q != to) postInvalidateOnAnimation();", "postInvalidateOnAnimation();"),
    ("pad: own arrows always", MP + "ShiftRangeView.java", "        if (ownArrows) {\n            float d = 240 * s", "        if (true) {\n            float d = 240 * s"),
    ("arrows mirrored in Arabic", MP + "EdgeArrowsView.java", "        setLayoutDirection(LAYOUT_DIRECTION_LTR);\n", ""),
    # texts
    ("ru: no digital name", RU, '    <string name="lumen_digital_zoom">Цифровой зум</string>\n', ""),
    ("ru: no digital shift name", RU, '    <string name="lumen_digital_shift">Цифровой сдвиг</string>\n', ""),
    ("ru: test chart in English", RU, '<string name="lumen_test_chart">Тестовая таблица</string>', '<string name="lumen_test_chart">Test chart</string>'),
    ("ru: lossless in English", RU, "Без потери чёткости", "No loss of sharpness"),
]
NEED = ["apps/LumenProjector", "apps/core/lumen-menu", "apps/core/lumen-common-strings", "apps/core/lumen-testkit",
        "apps/core/lumen-ui",
        "apps/core/lumen-gmpf", "apps/i18n",
        "tools", "devices"]


def run(root):
    out = tempfile.mkdtemp()
    try:
        javac = lambda *f: subprocess.run(["javac", "-nowarn", "-proc:none", "-encoding", "UTF-8", "-d", out] + list(f),
                                          capture_output=True).returncode == 0
        if not javac(os.path.join(root, CP, "ZoomScale.java"), os.path.join(root, "apps/LumenProjector/core/test/beta6/ZoomScaleTest.java")):
            return "compile"
        if subprocess.run(["java", "-cp", out, "org.lumen.projector.panel.ZoomScaleTest"], capture_output=True).returncode:
            return "ZoomScaleTest"
        if not javac(os.path.join(root, MN, "ZoomDial.java"), os.path.join(root, MN, "PictureSpot.java"),
                     os.path.join(root, "apps/core/lumen-menu/test/zoomstage/ZoomStageTest.java")):
            return "compile"
        if subprocess.run(["java", "-cp", out, "org.lumen.menu.ZoomStageTest"], capture_output=True).returncode:
            return "ZoomStageTest"
        if subprocess.run(["python3", "-B", os.path.join(root, "apps/core/lumen-menu/test/zoomstage/zoom_wiring.py"), root],
                          capture_output=True).returncode:
            return "zoom_wiring"
        env = dict(os.environ, LUMEN_GSI=root)
        if subprocess.run(["python3", "-B", os.path.join(root, "apps/LumenProjector/core/test/beta6/check_wiring.py")],
                          capture_output=True, env=env).returncode:
            return "beta6 wiring"
        if subprocess.run(["sh", os.path.join(root, "apps/core/lumen-menu/test/screens/run.sh")], capture_output=True).returncode:
            return "screens"
        return None
    finally:
        shutil.rmtree(out, ignore_errors=True)


def main():
    scratch = tempfile.mkdtemp()
    try:
        root = os.path.join(scratch, "g")
        for d in NEED:
            shutil.copytree(os.path.join(G, d), os.path.join(root, d), dirs_exist_ok=True)
        shutil.copy2(os.path.join(G, "apps/check_hal_callers.py"), os.path.join(root, "apps/check_hal_callers.py"))
        base = run(root)
        if base:
            print("baseline RED (%s): fix the tests first" % base)
            return 1
        alive = 0
        for name, rel, old, new in MUTANTS:
            p = os.path.join(root, rel)
            src = open(p, encoding="utf-8").read()
            if src.count(old) != 1:
                print("STALE %s: the mutated text is not there once" % name)
                alive += 1
                continue
            open(p, "w", encoding="utf-8").write(src.replace(old, new))
            try:
                caught = run(root)
            finally:
                open(p, "w", encoding="utf-8").write(src)
            print(("killed  %-45s by %s" % (name, caught)) if caught else ("ALIVE   " + name))
            alive += 0 if caught else 1
        print("zoomstage mutants: %d/%d killed" % (len(MUTANTS) - alive, len(MUTANTS)))
        return 1 if alive else 0
    finally:
        shutil.rmtree(scratch, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
