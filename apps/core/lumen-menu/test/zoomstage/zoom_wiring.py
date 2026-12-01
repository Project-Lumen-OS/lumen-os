#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Wiring of the zoom and shift screen (branch z9x-zoom-shift-1129), source
level: the families' flags (the Z9X with the stock digital tail and the picture position, the HB size only), the
optical zoom panel on the shared ZoomStage with the 118 digital steps, the 186 picture reads, the stock four way 141
check and the dial's ratio reads (153(11,10) / (13,10)), the stage's pages, titles, arrows and one row of key hints,
and the texts in every language.
  python3 apps/core/lumen-menu/test/zoomstage/zoom_wiring.py [GSI_ROOT]"""
import os, re, sys

G = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), *[".."] * 5))
n = bad = 0


def ok(what, cond):
    global n, bad
    n += 1
    if not cond:
        bad += 1
        print("FAIL " + what)


def read(rel):
    with open(os.path.join(G, rel), encoding="utf-8") as f:
        return f.read()


def body(src, head, length=4000):
    i = src.find(head)
    return src[i:i + length] if i >= 0 else ""


def method(src, head):
    """The text of one method: from its head to the matching close brace."""
    i = src.find(head)
    if i < 0:
        return ""
    j = src.find("{", i)
    depth = 0
    for k in range(j, len(src)):
        depth += {"{": 1, "}": -1}.get(src[k], 0)
        if depth == 0:
            return src[i:k + 1]
    return src[i:]


V = "apps/LumenProjector/vendor/xgimi/"
z9 = read(V + "hidl-gmpf/src/org/lumen/projector/Family.java")
hb = read(V + "aidl-gmpf/src/org/lumen/projector/Family.java")
ok("Z9X: digital tail", "public static final boolean ZOOM_DIGITAL = true;" in z9)
ok("Z9X: picture position", "public static final boolean ZOOM_SHIFT = true;" in z9)
ok("Z9X: 118 in the log", 'ZOOM_DIGITAL_CALL = "118";' in z9)
zp = method(z9, "public static PictureSpot zoomPicture(GmpfClient g, String tag)")
ok("Z9X picture: 186 corners in the panel", "KstPoint k = g.getKeystonePoints();" in zp
   and "PictureSpot.of(c, KstPoint.PANEL_W, KstPoint.PANEL_H, PictureSpot.ways(w[0], w[1], w[2], w[3]))" in zp)
ok("Z9X picture: the corners in TL TR BR BL order", "k.x(KstPoint.TL), k.y(KstPoint.TL), k.x(KstPoint.TR), k.y(KstPoint.TR)," in zp
   and "k.x(KstPoint.BR), k.y(KstPoint.BR), k.x(KstPoint.BL), k.y(KstPoint.BL)}" in zp)
ok("Z9X picture: the stock four way check", "int[] w = g.shiftChecks();" in zp)
ok("HB picture: never read", "return PictureSpot.UNKNOWN;" in method(hb, "public static PictureSpot zoomPicture(GmpfClient g, String tag)"))
gb = read("apps/core/lumen-gmpf/src/org/lumen/projector/hal/GmpfBase.java")
dh = method(gb, "public int digitalZoomHome(int from)")
ok("digital home: neighbour steps, each read back", "setDigitalZoomStep(d - 1)" in dh and "int now = getZoomStep()[2];" in dh)
ok("digital home: stops on a refusal or no move", "if (r != 0 || now >= d)" in dh)
sc = method(gb, "public int[] shiftChecks()")
ok("four way check: up, down, left, right, each a check", "{ShiftDir.UP, ShiftDir.DOWN, ShiftDir.LEFT, ShiftDir.RIGHT}" in sc
   and "r[i] = shiftPicture(ways[i], true);" in sc and "r[i] = -2;" in sc)
er = method(gb, "public int getZoomEndRatio()")
lr = method(gb, "public int getZoomLimitRatio()")
ok("ratio reads: zoomControl(11, 10) and (13, 10), gated as the lens",
   "wire.i32I32RetI32(key(ZOOM_CONTROL), ZOOM_END_RATIO, ZOOM_STEPS)" in er and "GmpfGate.OPTICAL_ZOOM" in er
   and "wire.i32I32RetI32(key(ZOOM_CONTROL), ZOOM_LIMIT_RATIO, ZOOM_STEPS)" in lr and "GmpfGate.OPTICAL_ZOOM" in lr
   and "private static final int ZOOM_END_RATIO = 11;" in gb and "private static final int ZOOM_LIMIT_RATIO = 13;" in gb)
hc = read("apps/check_hal_callers.py")
ok("hal callers: 153 only home, the limit count and the two ratio reads",
   'ONLY_ARGS = {"GmpfClient.java": {153: {(5, 10), (11, 10), (12, 10), (13, 10)}, 241: {(0, 0)}}}' in hc)
ok("HB: no digital tail", "public static final boolean ZOOM_DIGITAL = false;" in hb)
ok("HB: size only", "public static final boolean ZOOM_SHIFT = false;" in hb)

oz = read("apps/LumenProjector/core/src/org/lumen/projector/panel/OpticalZoomPanel.java")
ent = method(oz, "private void enter(GmpfClient g, Gmpf2Client g2)")
ok("enter: scale with the digital steps", "new ZoomScale(range[2], Family.zoomHasLimit(g2) ? lim : 0, digitalSteps(range))" in ent)
ok("enter: the ratios read as stock (the limit one only with limit positions), a failed read leaves none",
   "int end = g.getZoomEndRatio(), lr = limitTotal > 0 ? g.getZoomLimitRatio() : end;" in ent
   and "endRatio = ZoomDial.ratio(end);" in ent and "limitRatio = ZoomDial.ratio(lr);" in ent
   and "endRatio = limitRatio = 0;" in ent
   and 0 < ent.find("limitTotal = scale.limit();") < ent.find("g.getZoomEndRatio()"))
ok("enter: a stray digital step settled before the first read",
   0 < ent.find("int home = g.digitalZoomHome(z[2]);") < ent.find("progress = startProgress = readProgress(g, g2);")
   and "if (z[2] != 0 && z[1] != max) {" in ent and "if (scale.digital() > 0) {" in ent)
ok("enter: the picture read where the family shifts",
   "final PictureSpot spot = Family.ZOOM_SHIFT ? noted(Family.zoomPicture(g, TAG)) : null;" in ent
   and "ui(() -> { render(); showSpot(spot); });" in ent)
ds = method(oz, "private static int digitalSteps(int[] range)")
ok("digital steps only where the family has them", "if (!Family.ZOOM_DIGITAL) return 0;" in ds)
ok("digital steps: a range from 0 within the bound", "range[3] != 0 || range[4] < 1 || range[4] > ZoomScale.MAX_DIGITAL" in ds
   and "return range[4];" in ds)
rp = method(oz, "private int readProgress(GmpfClient g, Gmpf2Client g2)")
ok("progress: the digital read only with the tail", "dig = scale.digital() > 0 ? z[2] : 0" in rp
   and "scale.progress(cur, lim, dig)" in rp)
st = method(oz, "private void step(GmpfClient g, Gmpf2Client g2, int dir)")
ok("step: 118 for a digital move", "digitalMove ? g.setDigitalZoomStep(mv[1]) : g.setOpticalZoomStep(mv[1])" in st
   and "digitalMove = mv[0] == ZoomScale.DIGITAL" in st)
ok("step: the picture read after a digital move",
   "final PictureSpot spot = Family.ZOOM_SHIFT && digitalMove ? noted(Family.zoomPicture(g, TAG)) : null;" in st)
rz = method(oz, "private void resetZoom(GmpfClient g, Gmpf2Client g2)")
ok("reset: the digital zoom home before the lens", 0 < rz.find("g.digitalZoomHome(dig)") < rz.find("g.zoomHome()"))
ok("reset: the picture read again", "final PictureSpot spot = Family.ZOOM_SHIFT ? noted(Family.zoomPicture(g, TAG)) : null;" in rz)
ok("picture: read through the family, nothing of the vendor in the panel",
   "KstPoint" not in oz and "check(g, ShiftDir" not in oz and "noted(Family.zoomPicture(g, TAG))" in oz)
ss = method(oz, "private void shiftStep(GmpfClient g, ShiftDir d)")
ok("shift: the picture read after every shift", "final PictureSpot spot = noted(Family.zoomPicture(g, TAG));" in ss
   and "showSpot(spot);" in ss)
ok("shift: check first, move on 0", "int r = check == 0 ? g.shiftPicture(d, false) : check;" in ss)
ky = method(oz, "protected boolean onKeyEvent(KeyEvent ev)")
ok("hold OK: the picture read on the Position page",
   "Hal.run((g, g2) -> { PictureSpot s = noted(Family.zoomPicture(g, TAG)); ui(() -> showSpot(s)); });" in ky
   and "if (shiftMode) {" in ky)
ok("OK: the test chart", "press == OkPress.SHORT && stage != null) stage.toggleChart();" in ky)
cv = method(oz, "protected View onCreateView(Context c)")
ok("view: the shared stage, tabs where the family shifts", "stage = new ZoomStage(c, Family.ZOOM_SHIFT);" in cv)
rd = method(oz, "private void render()")
ok("render: the dial scale with the ratios", "stage.scale(sc.limit(), sc.opticalLast(), last, endRatio, limitRatio);" in rd)
ok("render: size, the digital part named", "stage.zoom(p, last, sc.isDigital(p));" in rd)
ok("render: no counter line, no hint text from the panel", "zoom_position" not in rd and "hints(" not in oz
   and "keysHint" not in oz)
ok("render: the page", "stage.page(shiftMode);" in rd)
ok("no brick bar left", "SizeBar" not in oz and "drawRoundRect" not in oz)
ok("close: autofocus only when the lens moved", "endOptical != startOptical" in oz)

M = "apps/core/lumen-menu/src/org/lumen/projector/panel/"
zs = read(M + "ZoomStage.java")
ok("stage: the other page at 40 %", "static final float OTHER_PAGE = 0.4f;" in zs and "static final long FADE_MS = Motion.MS300;" in zs)
ok("stage: no pad without the Position page", "pad.setVisibility(hasPosition ? VISIBLE : GONE);" in zs)
ok("stage: tabs only with the Position page", "if (hasPosition) addTabs(c);" in zs)
sa = method(zs, "private void showArrows()")
ok("stage: Position arrows from the four way check", "if (position) arrows.set(PictureSpot.ALL, spot.ways());" in sa)
ok("stage: Size arrows left / right by the ends", "else arrows.set(PictureSpot.LEFT | PictureSpot.RIGHT, sizeWays);" in sa)
zm = method(zs, "public void zoom(int progress, int last, boolean isDigital)")
ok("stage: left lit until the smallest, right until the biggest",
   "sizeWays = (progress < last ? PictureSpot.LEFT : 0) | (progress > 0 ? PictureSpot.RIGHT : 0);" in zm)
ok("stage: the dial eased after the first show", "dial.show(progress, shown);" in zm and "shown = true;" in zm)
tt = method(zs, "private void showTitle(boolean animate)")
ok("stage: the title: Digital shift on Position, else the part",
   "position ? R.string.lumen_digital_shift\n                : digital ? R.string.lumen_digital_zoom : R.string.lumen_optical_zoom" in tt)
sl = method(zs, "private void showLine()")
ok("stage: one quiet line: a note, else the lossless subtitle only on the lossless Size page",
   "boolean lossless = !position && !digital;" in sl
   and "note.length() > 0 ? note : lossless ? getContext().getString(R.string.lumen_zoom_lossless) : \"\"" in sl)
ok("stage: no size counter, no sideways words, no second hint line", "lumen_zoom_fewer_pixels" not in zs
   and "value.setText" not in zs and "setNames" not in zs and "hint2" not in zs)
sg = method(zs, "private void showGuide()")
ok("stage: one key row: hold OK (with Position), arrows, OK test chart, MENU reset",
   "guide.set(new int[] {KeyCap.HOLD_OK, arrowsKey, KeyCap.OK, KeyCap.MENU}," in sg
   and "guide.set(new int[] {arrowsKey, KeyCap.OK, KeyCap.MENU}, new CharSequence[] {arrowsWord, chart, reset});" in sg
   and "if (hasPosition) {" in sg)
ok("stage: the arrows' hint follows the page", "int arrowsKey = position ? KeyCap.ARROWS : KeyCap.LEFT_RIGHT;" in sg
   and "position ? R.string.lumen_move : R.string.lumen_qpd_zoom" in sg)
ok("stage: hold OK names the other page", "c.getString(position ? R.string.lumen_size : R.string.lumen_position)" in sg)
ok("stage: the guide follows the page", "showGuide();" in method(zs, "public void page(boolean positionPage)"))
kg = read(M + "KeyGuide.java")
theme = read("apps/core/lumen-ui/src/org/lumen/ui/theme/Theme.java")    # the roles of the key guide
ok("guide: stock sizes (cap 48, gap 8, 48 between, 28 px at 50 % white) from the theme",
   "static final float CAP = 48f, GAP = Space.ICON_GAP_KEY_GUIDE, BETWEEN = Space.ITEM_GAP_KEY_GUIDE;" in kg
   and "TEXT = org.lumen.ui.theme.Theme.Text.HINT_KEY_GUIDE;" in kg and "COLOUR = Theme.TEXT_FAINT;" in kg
   and "Ui.text(word, TEXT, COLOUR);" in kg
   and "@ThemeDimen public static final int ICON_GAP_KEY_GUIDE = 8;" in theme
   and "@ThemeDimen public static final int ITEM_GAP_KEY_GUIDE = 48;" in theme
   and "HINT_KEY_GUIDE = new TextStyle(Type.T28, Weight.REGULAR);" in theme)
ok("guide: in reading order (start margins, no left / right)", "setMarginStart(" in kg and "leftMargin" not in kg
   and "LAYOUT_DIRECTION_LTR" not in kg)
kc = read(M + "KeyCap.java")
ok("caps: own drawing, the mark cut out of a 40 px disc", "PorterDuff.Mode.DST_OUT" in kc and "DISC = 40f" in kc
   and "R.drawable.lumen_ic_settings" in kc and "setImageResource" not in kc)
dv = read(M + "ZoomDialView.java")
ok("dial: ratio labels along the lens part, no words on the ring", "c.drawText(ZoomDial.label(r), cx, cy - rb, text);" in dv
   and "drawTextOnPath" not in dv)
ok("dial: the scale bright, the rest grey", "ZoomDial.onScale(t) ? ZoomDial.SCALE : ZoomDial.REST" in dv)
pg = method(zs, "public void page(boolean positionPage)")
ok("stage: page fades", "dial.animate().alpha(p ? OTHER_PAGE : 1f)" in pg and "pad.animate().alpha(p ? 1f : OTHER_PAGE)" in pg)
for f in ("ZoomDialView.java", "EdgeArrowsView.java", "ShiftRangeView.java"):
    ok(f + ": left to right in every language", "setLayoutDirection(LAYOUT_DIRECTION_LTR);" in read(M + f))
ok("pad: the picture glides", "static final long GLIDE_MS = 220;" in read(M + "ShiftRangeView.java"))

# the new texts in English and every locale, the removed one nowhere
R = os.path.join(G, "apps/core/lumen-common-strings/res")
KEYS = ("lumen_digital_zoom", "lumen_zoom_lossless", "lumen_digital_shift", "lumen_test_chart")
en = read("apps/core/lumen-common-strings/res/values/lumen_strings.xml")
dirs = sorted(d for d in os.listdir(R) if d.startswith("values-"))
ok("17 locale dirs", len(dirs) == 17)
for d in dirs:
    x = read("apps/core/lumen-common-strings/res/%s/lumen_strings.xml" % d)
    for k in KEYS:
        m = re.search(r'<string name="%s">([^<]+)</string>' % k, x)
        ok("%s: %s" % (d, k), m is not None and m.group(1).strip() != "")
        e = re.search(r'<string name="%s">([^<]+)</string>' % k, en)
        ok("%s: %s translated" % (d, k), m is not None and e is not None and (m.group(1) != e.group(1) or d.startswith("values-zh")))
    ok("%s: no fewer pixels line" % d, "lumen_zoom_fewer_pixels" not in x)
for f in sorted(os.listdir(os.path.join(G, "apps/i18n/langs"))):
    ok("langs %s: no fewer pixels line" % f, "lumen_zoom_fewer_pixels" not in read("apps/i18n/langs/" + f))
ok("en: Digital shift", '<string name="lumen_digital_shift">Digital shift</string>' in en)
ok("ru: Цифровой сдвиг", '<string name="lumen_digital_shift">Цифровой сдвиг</string>' in read(
    "apps/core/lumen-common-strings/res/values-ru/lumen_strings.xml"))
print("zoom wiring: %d/%d passed" % (n - bad, n))
sys.exit(1 if bad else 0)
