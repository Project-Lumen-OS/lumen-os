// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * The numbers of the zoom and shift screen: ZoomDial (the scale of the stock CompositeDialView with its ratios, on the Z9X a limit, 12 steps of
 * the lens and 36 digital ones) and PictureSpot (the corners of the vendor in the panel, and where the picture can still go).
 */
final class ZoomStageTest {
    private static int[] count(float[][] t) {
        int[] k = new int[5];
        for (float[] x : t) k[(int) x[1]]++;
        return k;
    }

    private static boolean rising(float[][] t) {
        for (int i = 1; i < t.length; i++) if (t[i][0] <= t[i - 1][0]) return false;
        return t[t.length - 1][0] < 360f;
    }

    /** The Z9X with the vendor's ratios. */
    private final ZoomDial d = new ZoomDial(1, 13, 49, 130, 132);

    @Test void theAnglesOfTheZ9x() {
        // the Z9X with the vendor's ratios (zoom.ini zoomRatio 130, zoomLimitRatio 132): limit 1 + 12 lens steps, 36
        // digital steps; stock getTarget: 4.8 degrees the limit position, 72 the lens, 2 each digital step
        assertWithMessage("position 0 under the needle").that(d.angle(0)).isWithin(1e-3f).of(0f);
        assertWithMessage("the limit position = (1.32 - 1.30) / 0.05 x 12").that(d.angle(1)).isWithin(1e-3f).of(4.8f);
        assertWithMessage("one lens step = 72 / 12").that(d.angle(2)).isWithin(1e-3f).of(10.8f);
        assertWithMessage("lossless end").that(d.angle(13)).isWithin(1e-3f).of(76.8f);
        assertWithMessage("first digital step = +2 deg").that(d.angle(14)).isWithin(1e-3f).of(78.8f);
        assertWithMessage("last").that(d.angle(49)).isWithin(1e-3f).of(148.8f);
        assertWithMessage("span").that(d.span()).isWithin(1e-3f).of(148.8f);
        assertWithMessage("clamped below").that(d.angle(-3)).isWithin(1e-3f).of(0f);
        assertWithMessage("clamped above").that(d.angle(60)).isWithin(1e-3f).of(148.8f);
        assertWithMessage("13 is lossless").that(d.digital(13)).isFalse();
        assertWithMessage("14 is digital").that(d.digital(14)).isTrue();
        assertWithMessage("lossless arc end").that(d.losslessArc()[1]).isWithin(1e-3f).of(76.8f);
        assertWithMessage("digital arc").that(d.digitalArc()[1] - d.digitalArc()[0]).isWithin(1e-3f).of(72f);
    }

    @Test void theLabelsAreTheRatiosOfTheLens() {
        // the ratio labels: 1.3x at the lens start down to 1.0x at the lens end, every 0.05x, none on the digital part
        int[] l = d.labels();
        assertWithMessage("seven labels").that(l.length).isEqualTo(7);
        assertWithMessage("first label the end ratio").that(l[0]).isEqualTo(130);
        assertWithMessage("last label 1.0x").that(l[l.length - 1]).isEqualTo(100);
        assertWithMessage("1.3x at the lens start").that(d.labelAngle(130)).isWithin(1e-3f).of(4.8f);
        assertWithMessage("1.25x 12 deg on").that(d.labelAngle(125)).isWithin(1e-3f).of(16.8f);
        assertWithMessage("1.0x at the lens end").that(d.labelAngle(100)).isWithin(1e-3f).of(d.angle(13));
        assertWithMessage("label 1.3x").that(ZoomDial.label(130)).isEqualTo("1.3x");
        assertWithMessage("label 1.25x").that(ZoomDial.label(125)).isEqualTo("1.25x");
        assertWithMessage("label 1.0x").that(ZoomDial.label(100)).isEqualTo("1.0x");
        assertWithMessage("label 1.05x").that(ZoomDial.label(105)).isEqualTo("1.05x");
        assertWithMessage("label 1.32x").that(ZoomDial.label(132)).isEqualTo("1.32x");
        assertWithMessage("label 2.0x").that(ZoomDial.label(200)).isEqualTo("2.0x");
        // stock getEndRation: up to 1.0x reads as 1.25x, at most 2.0x
        assertWithMessage("ratio kept").that(ZoomDial.ratio(130)).isEqualTo(130);
        assertWithMessage("ratio 1.0x is 1.25x").that(ZoomDial.ratio(100)).isEqualTo(125);
        assertWithMessage("ratio failed read is 1.25x").that(ZoomDial.ratio(-1)).isEqualTo(125);
        assertWithMessage("ratio capped").that(ZoomDial.ratio(250)).isEqualTo(200);
    }

    @Test void everyLabelHasALongTick() {
        int[] l = d.labels();
        float[][] t = d.ticks();
        int[] k = count(t);
        assertWithMessage("fine ticks: 4 on the limit part, 54 on the lens part").that(k[ZoomDial.FINE]).isEqualTo(58);
        assertWithMessage("a long tick at every 0.05x").that(k[ZoomDial.MAJOR]).isEqualTo(7);
        assertWithMessage("one tick per digital step").that(k[ZoomDial.DIGITAL]).isEqualTo(36);
        assertWithMessage("grey rest round the circle").that(k[ZoomDial.GREY] + k[ZoomDial.GREY_LONG]).isEqualTo(210);
        assertWithMessage("every tenth grey tick long").that(k[ZoomDial.GREY_LONG]).isEqualTo(21);
        assertWithMessage("ticks in order, none twice, none on 360").that(rising(t)).isTrue();
        assertWithMessage("first tick at 0").that(t[0][0]).isWithin(1e-3f).of(0f);
        assertWithMessage("the limit part is fine ticks").that(t[0][1]).isEqualTo((float) ZoomDial.FINE);
        int majors = 0;
        for (float[] x : t) {
            if (x[1] != ZoomDial.MAJOR) continue;
            boolean onLabel = false;
            for (int r : l) onLabel |= Math.abs(d.labelAngle(r) - x[0]) < 1e-3f;
            if (onLabel) majors++;
        }
        assertWithMessage("every long tick carries a label").that(majors).isEqualTo(7);
        assertWithMessage("scale ticks bright").that(ZoomDial.onScale(new float[] {80f, ZoomDial.DIGITAL})).isTrue();
        assertWithMessage("rest grey").that(ZoomDial.onScale(new float[] {200f, ZoomDial.GREY_LONG})).isFalse();
        assertWithMessage("long: a 0.05x mark").that(ZoomDial.longTick(new float[] {4.8f, ZoomDial.MAJOR})).isTrue();
        assertWithMessage("short: a digital step").that(ZoomDial.longTick(new float[] {80f, ZoomDial.DIGITAL})).isFalse();
    }

    @Test void withoutTheRatiosEveryPositionIsSixDegrees() {
        // without the ratios (a failed read): 6 degrees and a long tick on every lossless position, no labels
        ZoomDial u = new ZoomDial(13, 49);
        assertWithMessage("unknown: one position = 6 deg").that(u.angle(1)).isWithin(1e-3f).of(6f);
        assertWithMessage("unknown: lossless end").that(u.angle(13)).isWithin(1e-3f).of(78f);
        assertWithMessage("unknown: span").that(u.span()).isWithin(1e-3f).of(150f);
        assertWithMessage("unknown: no labels").that(u.labels().length).isEqualTo(0);
        int[] uk = count(u.ticks());
        assertWithMessage("unknown: a long tick on every lossless position").that(uk[ZoomDial.MAJOR]).isEqualTo(14);
        assertWithMessage("unknown: four fine ticks between two positions").that(uk[ZoomDial.FINE]).isEqualTo(13 * 4);
        assertWithMessage("unknown: digital ticks").that(uk[ZoomDial.DIGITAL]).isEqualTo(36);
        assertWithMessage("unknown: ticks in order").that(rising(u.ticks())).isTrue();
        assertWithMessage("unknown with limit: still 6 deg").that(new ZoomDial(1, 13, 49, 0, 0).angle(1)).isWithin(1e-3f).of(6f);
    }

    @Test void aLensWithoutADigitalPartAndOneWithAStepLess() {
        // a model without a digital tail (the HB: limit 1 + 12), and one whose lens refused its last step (11)
        ZoomDial h = new ZoomDial(1, 13, 13, 130, 132);
        assertWithMessage("HB span").that(h.span()).isWithin(1e-3f).of(76.8f);
        assertWithMessage("HB digital arc empty").that(h.digitalArc()[1] - h.digitalArc()[0]).isWithin(1e-3f).of(0f);
        assertWithMessage("HB no digital ticks").that(count(h.ticks())[ZoomDial.DIGITAL]).isEqualTo(0);
        ZoomDial s = new ZoomDial(1, 12, 12, 130, 132);
        assertWithMessage("11 lens steps still span 1.3x .. 1.0x").that(s.angle(12)).isWithin(1e-3f).of(76.8f);
        assertWithMessage("11 lens steps: 72 / 11 each").that(s.angle(2) - s.angle(1)).isWithin(1e-3f).of(72f / 11f);
        assertWithMessage("11 lens steps: seven labels").that(s.labels().length).isEqualTo(7);
    }

    @Test void theShownPositionStandsUnderTheNeedle() {
        // screen angles: the shown position under the needle, later positions clockwise
        assertWithMessage("under the needle").that(ZoomDial.screen(78f, 78f)).isWithin(1e-3f).of(0f);
        assertWithMessage("next to the right").that(ZoomDial.screen(84f, 78f)).isWithin(1e-3f).of(6f);
        assertWithMessage("passed to the left").that(ZoomDial.screen(72f, 78f)).isWithin(1e-3f).of(-6f);
        assertWithMessage("wraps past 180").that(ZoomDial.screen(10f, 300f)).isWithin(1e-3f).of(70f);
        assertWithMessage("wraps below -180").that(ZoomDial.screen(300f, 10f)).isWithin(1e-3f).of(-70f);
        // the stock mask: the upper half whole, nothing at 6 o'clock
        assertWithMessage("fade top").that(ZoomDial.fade(0f)).isWithin(1e-3f).of(1f);
        assertWithMessage("fade 3 o'clock").that(ZoomDial.fade(90f)).isWithin(1e-3f).of(1f);
        assertWithMessage("fade 9 o'clock").that(ZoomDial.fade(-90f)).isWithin(1e-3f).of(1f);
        assertWithMessage("fade bottom").that(ZoomDial.fade(180f)).isWithin(1e-3f).of(0f);
        assertWithMessage("fade half way down").that(ZoomDial.fade(120f)).isWithin(1e-3f).of(0.5f);
    }

    @Test void theDialEasesAsInTheStock() {
        // the stock animator: a tenth of the gap, then onto the target
        assertWithMessage("ease a tenth").that(ZoomDial.ease(0f, 10f)).isWithin(1e-3f).of(1f);
        assertWithMessage("ease back a tenth").that(ZoomDial.ease(10f, 0f)).isWithin(1e-3f).of(9f);
        assertWithMessage("ease snaps").that(ZoomDial.ease(5.0001f, 5f)).isWithin(1e-3f).of(5f);
        float x = 0f;
        int frames = 0;
        while (x != 6f && frames < 1000) { x = ZoomDial.ease(x, 6f); frames++; }
        assertWithMessage("ease arrives").that(x).isEqualTo(6f);
        assertWithMessage("ease takes the stock time (about 1.6 s at 60 fps)").that(frames > 60 && frames < 130).isTrue();
    }

    @Test void positionsInAWrongOrderAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> new ZoomDial(5, 4));
        assertThrows(IllegalArgumentException.class, () -> new ZoomDial(3, 2, 9, 130, 132));
    }

    private static final int W = 3840, H = 2160;

    @Test void thePictureStandsWhereTheCornersOfTheVendorPutIt() {
        // the vendor full frame (persist.sys.keystone.positions default): the whole panel, nothing free
        PictureSpot full = PictureSpot.of(new int[] {0, 0, 3839, 0, 3839, 2159, 0, 2159}, W, H, 0);
        assertWithMessage("full known").that(full.known()).isTrue();
        assertWithMessage("full fills").that(full.full()).isTrue();
        assertWithMessage("full TL").that(full.x(PictureSpot.TL)).isWithin(1e-3f).of(0f);
        assertWithMessage("full BR y").that(full.y(PictureSpot.BR)).isWithin(1e-3f).of(2159f / 2160f);
        // after the digital zoom: 80 % of each side, moved to the right edge
        PictureSpot s = PictureSpot.of(new int[] {700, 216, 3772, 216, 3772, 1944, 700, 1944}, W, H,
                PictureSpot.ways(0, 0, 0, -1));
        assertWithMessage("moved known").that(s.known()).isTrue();
        assertWithMessage("moved left edge").that(s.x(PictureSpot.TL)).isWithin(1e-3f).of(700f / 3840f);
        assertWithMessage("moved fill").that(s.fill()).isWithin(1e-3f).of((3072f / 3840f) * (1728f / 2160f));
        assertWithMessage("moved not full").that(s.full()).isFalse();
        assertWithMessage("can go left").that(s.can(PictureSpot.LEFT)).isTrue();
        assertWithMessage("cannot go right").that(s.can(PictureSpot.RIGHT)).isFalse();
        assertWithMessage("can go up").that(s.can(PictureSpot.UP)).isTrue();
        assertWithMessage("can go down").that(s.can(PictureSpot.DOWN)).isTrue();
        assertWithMessage("ways bits").that(s.ways()).isEqualTo(PictureSpot.UP | PictureSpot.DOWN | PictureSpot.LEFT);
        // a keystone shape from a test Z9X log (GetCorrectKeystone 2026-10-06): TL, TR, BR, BL
        PictureSpot k = PictureSpot.of(new int[] {200, 300, 3594, 14, 3798, 1968, 86, 2108}, W, H, PictureSpot.ALL);
        assertWithMessage("keystone known").that(k.known()).isTrue();
        assertWithMessage("keystone not full").that(k.full()).isFalse();
        assertWithMessage("keystone all ways").that(k.ways()).isEqualTo(PictureSpot.ALL);
    }

    @Test void cornersThatCannotBeAreUnknown() {
        // broken reads stay unknown, the ways kept
        assertWithMessage("null").that(PictureSpot.of(null, W, H, 3).known()).isFalse();
        assertWithMessage("null keeps ways").that(PictureSpot.of(null, W, H, 3).ways()).isEqualTo(3);
        assertWithMessage("7 numbers").that(PictureSpot.of(new int[7], W, H, 0).known()).isFalse();
        assertWithMessage("outside the panel").that(PictureSpot.of(new int[] {0, 0, 3841, 0, 3839, 2159, 0, 2159}, W, H, 0).known()).isFalse();
        assertWithMessage("negative").that(PictureSpot.of(new int[] {-1, 0, 3839, 0, 3839, 2159, 0, 2159}, W, H, 0).known()).isFalse();
        assertWithMessage("crossed (TR and BR swapped)").that(PictureSpot.of(new int[] {0, 0, 3839, 2159, 3839, 0, 0, 2159}, W, H, 0).known()).isFalse();
        assertWithMessage("folded in (BR inside the picture)").that(PictureSpot.of(new int[] {0, 0, 3839, 0, 1200, 700, 0, 2159}, W, H, 0).known()).isFalse();
        assertWithMessage("all zeros").that(PictureSpot.of(new int[8], W, H, 0).known()).isFalse();
        assertWithMessage("tiny").that(PictureSpot.of(new int[] {1900, 1000, 2000, 1000, 2000, 1060, 1900, 1060}, W, H, 0).known()).isFalse();
        assertWithMessage("no panel").that(PictureSpot.of(new int[] {0, 0, 1, 0, 1, 1, 0, 1}, 0, H, 0).known()).isFalse();
        assertWithMessage("unknown fills (nothing shown free)").that(PictureSpot.UNKNOWN.full()).isTrue();
        assertWithMessage("unknown x NaN").that(Float.isNaN(PictureSpot.UNKNOWN.x(PictureSpot.TL))).isTrue();
    }

    @Test void theWaysThatThePictureCanGo() {
        PictureSpot s = PictureSpot.of(new int[] {700, 216, 3772, 216, 3772, 1944, 700, 1944}, W, H, 0);
        assertWithMessage("withWays keeps corners").that(s.withWays(PictureSpot.ALL).x(PictureSpot.TL) == s.x(PictureSpot.TL)).isTrue();
        assertWithMessage("withWays sets ways").that(s.withWays(PictureSpot.ALL).ways()).isEqualTo(PictureSpot.ALL);
        assertWithMessage("ways all possible").that(PictureSpot.ways(0, 0, 0, 0)).isEqualTo(PictureSpot.ALL);
        assertWithMessage("ways none").that(PictureSpot.ways(-1, -1, -1, -1)).isEqualTo(0);
        assertWithMessage("ways refused call is no way").that(PictureSpot.ways(5, 0, 0, 0)).isEqualTo(PictureSpot.ALL & ~PictureSpot.UP);
        assertWithMessage("ways extra bits dropped").that(PictureSpot.UNKNOWN.withWays(0xFF).ways()).isEqualTo(PictureSpot.ALL);
    }
}
