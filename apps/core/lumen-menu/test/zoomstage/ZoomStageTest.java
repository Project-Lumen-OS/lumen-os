// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * Host test of the zoom and shift screen's numbers: ZoomDial (the stock CompositeDialView scale and its zoom ratios,
 * the Z9X 50 positions of limit + 12 lens steps + 36 digital steps) and PictureSpot (the vendor's corners in the panel, the four way check).
 *   sh apps/core/lumen-menu/test/run.sh (compiled with the other lumen-menu tests)
 */
public final class ZoomStageTest {
    static int n, bad;

    static void eq(String what, Object got, Object want) {
        n++;
        boolean ok = want == null ? got == null : want.equals(got);
        if (!ok) {
            bad++;
            System.out.println("FAIL " + what + ": got " + got + ", want " + want);
        }
    }

    static void near(String what, float got, float want) {
        n++;
        if (Math.abs(got - want) > 1e-3f) {
            bad++;
            System.out.println("FAIL " + what + ": got " + got + ", want " + want);
        }
    }

    public static void main(String[] a) {
        dial();
        spot();
        System.out.println("ZoomStageTest: " + (n - bad) + "/" + n + " passed");
        if (bad != 0) System.exit(1);
    }

    static int[] count(float[][] t) {
        int[] k = new int[5];
        for (float[] x : t) k[(int) x[1]]++;
        return k;
    }

    static boolean rising(float[][] t) {
        for (int i = 1; i < t.length; i++) if (t[i][0] <= t[i - 1][0]) return false;
        return t[t.length - 1][0] < 360f;
    }

    static void dial() {
        // the Z9X with the vendor's ratios (zoom.ini zoomRatio 130, zoomLimitRatio 132): limit 1 + 12 lens steps, 36
        // digital steps; stock getTarget: 4.8 degrees the limit position, 72 the lens, 2 each digital step
        ZoomDial d = new ZoomDial(1, 13, 49, 130, 132);
        near("position 0 under the needle", d.angle(0), 0f);
        near("the limit position = (1.32 - 1.30) / 0.05 x 12", d.angle(1), 4.8f);
        near("one lens step = 72 / 12", d.angle(2), 10.8f);
        near("lossless end", d.angle(13), 76.8f);
        near("first digital step = +2 deg", d.angle(14), 78.8f);
        near("last", d.angle(49), 148.8f);
        near("span", d.span(), 148.8f);
        near("clamped below", d.angle(-3), 0f);
        near("clamped above", d.angle(60), 148.8f);
        eq("13 is lossless", d.digital(13), false);
        eq("14 is digital", d.digital(14), true);
        near("lossless arc end", d.losslessArc()[1], 76.8f);
        near("digital arc", d.digitalArc()[1] - d.digitalArc()[0], 72f);
        // the ratio labels: 1.3x at the lens start down to 1.0x at the lens end, every 0.05x, none on the digital part
        int[] l = d.labels();
        eq("seven labels", l.length, 7);
        eq("first label the end ratio", l[0], 130);
        eq("last label 1.0x", l[l.length - 1], 100);
        near("1.3x at the lens start", d.labelAngle(130), 4.8f);
        near("1.25x 12 deg on", d.labelAngle(125), 16.8f);
        near("1.0x at the lens end", d.labelAngle(100), d.angle(13));
        eq("label 1.3x", ZoomDial.label(130), "1.3x");
        eq("label 1.25x", ZoomDial.label(125), "1.25x");
        eq("label 1.0x", ZoomDial.label(100), "1.0x");
        eq("label 1.05x", ZoomDial.label(105), "1.05x");
        eq("label 1.32x", ZoomDial.label(132), "1.32x");
        eq("label 2.0x", ZoomDial.label(200), "2.0x");
        // stock getEndRation: up to 1.0x reads as 1.25x, at most 2.0x
        eq("ratio kept", ZoomDial.ratio(130), 130);
        eq("ratio 1.0x is 1.25x", ZoomDial.ratio(100), 125);
        eq("ratio failed read is 1.25x", ZoomDial.ratio(-1), 125);
        eq("ratio capped", ZoomDial.ratio(250), 200);
        float[][] t = d.ticks();
        int[] k = count(t);
        eq("fine ticks: 4 on the limit part, 54 on the lens part", k[ZoomDial.FINE], 58);
        eq("a long tick at every 0.05x", k[ZoomDial.MAJOR], 7);
        eq("one tick per digital step", k[ZoomDial.DIGITAL], 36);
        eq("grey rest round the circle", k[ZoomDial.GREY] + k[ZoomDial.GREY_LONG], 210);
        eq("every tenth grey tick long", k[ZoomDial.GREY_LONG], 21);
        eq("ticks in order, none twice, none on 360", rising(t), true);
        near("first tick at 0", t[0][0], 0f);
        eq("the limit part is fine ticks", t[0][1], (float) ZoomDial.FINE);
        int majors = 0;
        for (float[] x : t) {
            if (x[1] != ZoomDial.MAJOR) continue;
            boolean onLabel = false;
            for (int r : l) onLabel |= Math.abs(d.labelAngle(r) - x[0]) < 1e-3f;
            if (onLabel) majors++;
        }
        eq("every long tick carries a label", majors, 7);
        eq("scale ticks bright", ZoomDial.onScale(new float[] {80f, ZoomDial.DIGITAL}), true);
        eq("rest grey", ZoomDial.onScale(new float[] {200f, ZoomDial.GREY_LONG}), false);
        eq("long: a 0.05x mark", ZoomDial.longTick(new float[] {4.8f, ZoomDial.MAJOR}), true);
        eq("short: a digital step", ZoomDial.longTick(new float[] {80f, ZoomDial.DIGITAL}), false);
        // without the ratios (a failed read): 6 degrees and a long tick on every lossless position, no labels
        ZoomDial u = new ZoomDial(13, 49);
        near("unknown: one position = 6 deg", u.angle(1), 6f);
        near("unknown: lossless end", u.angle(13), 78f);
        near("unknown: span", u.span(), 150f);
        eq("unknown: no labels", u.labels().length, 0);
        int[] uk = count(u.ticks());
        eq("unknown: a long tick on every lossless position", uk[ZoomDial.MAJOR], 14);
        eq("unknown: four fine ticks between two positions", uk[ZoomDial.FINE], 13 * 4);
        eq("unknown: digital ticks", uk[ZoomDial.DIGITAL], 36);
        eq("unknown: ticks in order", rising(u.ticks()), true);
        near("unknown with limit: still 6 deg", new ZoomDial(1, 13, 49, 0, 0).angle(1), 6f);
        // a model without a digital tail (the HB: limit 1 + 12), and one whose lens refused its last step (11)
        ZoomDial h = new ZoomDial(1, 13, 13, 130, 132);
        near("HB span", h.span(), 76.8f);
        near("HB digital arc empty", h.digitalArc()[1] - h.digitalArc()[0], 0f);
        eq("HB no digital ticks", count(h.ticks())[ZoomDial.DIGITAL], 0);
        ZoomDial s = new ZoomDial(1, 12, 12, 130, 132);
        near("11 lens steps still span 1.3x .. 1.0x", s.angle(12), 76.8f);
        near("11 lens steps: 72 / 11 each", s.angle(2) - s.angle(1), 72f / 11f);
        eq("11 lens steps: seven labels", s.labels().length, 7);
        // screen angles: the shown position under the needle, later positions clockwise
        near("under the needle", ZoomDial.screen(78f, 78f), 0f);
        near("next to the right", ZoomDial.screen(84f, 78f), 6f);
        near("passed to the left", ZoomDial.screen(72f, 78f), -6f);
        near("wraps past 180", ZoomDial.screen(10f, 300f), 70f);
        near("wraps below -180", ZoomDial.screen(300f, 10f), -70f);
        // the stock mask: the upper half whole, nothing at 6 o'clock
        near("fade top", ZoomDial.fade(0f), 1f);
        near("fade 3 o'clock", ZoomDial.fade(90f), 1f);
        near("fade 9 o'clock", ZoomDial.fade(-90f), 1f);
        near("fade bottom", ZoomDial.fade(180f), 0f);
        near("fade half way down", ZoomDial.fade(120f), 0.5f);
        // the stock animator: a tenth of the gap, then onto the target
        near("ease a tenth", ZoomDial.ease(0f, 10f), 1f);
        near("ease back a tenth", ZoomDial.ease(10f, 0f), 9f);
        near("ease snaps", ZoomDial.ease(5.0001f, 5f), 5f);
        float x = 0f;
        int frames = 0;
        while (x != 6f && frames < 1000) { x = ZoomDial.ease(x, 6f); frames++; }
        eq("ease arrives", x, 6f);
        eq("ease takes the stock time (about 1.6 s at 60 fps)", frames > 60 && frames < 130, true);
        boolean threw = false;
        try { new ZoomDial(5, 4); } catch (IllegalArgumentException e) { threw = true; }
        eq("last before the lossless end refused", threw, true);
        threw = false;
        try { new ZoomDial(3, 2, 9, 130, 132); } catch (IllegalArgumentException e) { threw = true; }
        eq("limit past the lossless end refused", threw, true);
    }

    static void spot() {
        int W = 3840, H = 2160;
        // the vendor full frame (persist.sys.keystone.positions default): the whole panel, nothing free
        PictureSpot full = PictureSpot.of(new int[] {0, 0, 3839, 0, 3839, 2159, 0, 2159}, W, H, 0);
        eq("full known", full.known(), true);
        eq("full fills", full.full(), true);
        near("full TL", full.x(PictureSpot.TL), 0f);
        near("full BR y", full.y(PictureSpot.BR), 2159f / 2160f);
        // after the digital zoom: 80 % of each side, moved to the right edge
        PictureSpot s = PictureSpot.of(new int[] {700, 216, 3772, 216, 3772, 1944, 700, 1944}, W, H,
                PictureSpot.ways(0, 0, 0, -1));
        eq("moved known", s.known(), true);
        near("moved left edge", s.x(PictureSpot.TL), 700f / 3840f);
        near("moved fill", s.fill(), (3072f / 3840f) * (1728f / 2160f));
        eq("moved not full", s.full(), false);
        eq("can go left", s.can(PictureSpot.LEFT), true);
        eq("cannot go right", s.can(PictureSpot.RIGHT), false);
        eq("can go up", s.can(PictureSpot.UP), true);
        eq("can go down", s.can(PictureSpot.DOWN), true);
        eq("ways bits", s.ways(), PictureSpot.UP | PictureSpot.DOWN | PictureSpot.LEFT);
        // a keystone shape from a test Z9X log (GetCorrectKeystone 2026-10-06): TL, TR, BR, BL
        PictureSpot k = PictureSpot.of(new int[] {200, 300, 3594, 14, 3798, 1968, 86, 2108}, W, H, PictureSpot.ALL);
        eq("keystone known", k.known(), true);
        eq("keystone not full", k.full(), false);
        eq("keystone all ways", k.ways(), PictureSpot.ALL);
        // broken reads stay unknown, the ways kept
        eq("null", PictureSpot.of(null, W, H, 3).known(), false);
        eq("null keeps ways", PictureSpot.of(null, W, H, 3).ways(), 3);
        eq("7 numbers", PictureSpot.of(new int[7], W, H, 0).known(), false);
        eq("outside the panel", PictureSpot.of(new int[] {0, 0, 3841, 0, 3839, 2159, 0, 2159}, W, H, 0).known(), false);
        eq("negative", PictureSpot.of(new int[] {-1, 0, 3839, 0, 3839, 2159, 0, 2159}, W, H, 0).known(), false);
        eq("crossed (TR and BR swapped)", PictureSpot.of(new int[] {0, 0, 3839, 2159, 3839, 0, 0, 2159}, W, H, 0).known(), false);
        eq("folded in (BR inside the picture)", PictureSpot.of(new int[] {0, 0, 3839, 0, 1200, 700, 0, 2159}, W, H, 0).known(), false);
        eq("all zeros", PictureSpot.of(new int[8], W, H, 0).known(), false);
        eq("tiny", PictureSpot.of(new int[] {1900, 1000, 2000, 1000, 2000, 1060, 1900, 1060}, W, H, 0).known(), false);
        eq("no panel", PictureSpot.of(new int[] {0, 0, 1, 0, 1, 1, 0, 1}, 0, H, 0).known(), false);
        eq("unknown fills (nothing shown free)", PictureSpot.UNKNOWN.full(), true);
        eq("unknown x NaN", Float.isNaN(PictureSpot.UNKNOWN.x(PictureSpot.TL)), true);
        eq("withWays keeps corners", s.withWays(PictureSpot.ALL).x(PictureSpot.TL) == s.x(PictureSpot.TL), true);
        eq("withWays sets ways", s.withWays(PictureSpot.ALL).ways(), PictureSpot.ALL);
        eq("ways all possible", PictureSpot.ways(0, 0, 0, 0), PictureSpot.ALL);
        eq("ways none", PictureSpot.ways(-1, -1, -1, -1), 0);
        eq("ways refused call is no way", PictureSpot.ways(5, 0, 0, 0), PictureSpot.ALL & ~PictureSpot.UP);
        eq("ways extra bits dropped", PictureSpot.UNKNOWN.withWays(0xFF).ways(), PictureSpot.ALL);
    }
}
