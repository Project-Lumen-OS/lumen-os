// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.display.HidlStereo;
import org.lumen.projector.display.StereoRun;
import org.lumen.projector.picture.ContrastHold;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;

/** The stock's 3D of the Z9X and the RS 20 line, call by call: its refusals, its two calls, the end of its video. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class})
public final class HidlStereoTest extends GmpfSession {
    private static final String VIDEO = "180", HDR = "620", PICTURE_MODE = "666", LUMENS_MODE = "175", FORMAT = "192", TO_2D = "193",
            ENABLE = "190", ENABLE_TO_2D = "191";
    private StereoRun run;
    private String answer;

    @Before public void process() { ShadowProcess.setPid(4321); }

    @Override protected void boot() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        startProcess();
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    /** The projector plays a video in 2D, and the vendor takes 3D. */
    private void plays() {
        boot();
        for (String yes : new String[] {VIDEO, FORMAT, ENABLE, ENABLE_TO_2D}) Vendor.ANSWERS.put(yes, 1);
        run = new StereoRun(new HidlStereo());
    }

    private List<String> set(ThreeDMode mode) {
        answer = "failed";
        Hal.run((g, g2) -> answer = run.set(mode));
        settle();
        return order();
    }

    @Test public void theVideoItsKindAndThePictureModeAreKnownBeforeTheCall() {
        plays();
        assertThat(set(ThreeDMode.SBS)).containsAtLeast("666(0)", "175()", "180()", "620()", "190(2)").inOrder();
        assertThat(answer).isNull();
        assertThat(set(ThreeDMode.OFF)).containsExactly("190(1)");
    }

    @Test public void everyModeHasTheCallOfTheStock() {
        plays();
        assertThat(set(ThreeDMode.TB)).contains("190(3)");
        assertThat(set(ThreeDMode.SBS_2D)).contains("191(2)");
        assertThat(set(ThreeDMode.TB_2D)).contains("191(3)");
        assertThat(set(ThreeDMode.FRAME_PACKING)).isEmpty();
        assertThat(answer).isEqualTo("panel_3d_not_now");
    }

    @Test public void aRefusalNamesItsReasonAndSendsNothing() {
        plays();
        refused(VIDEO, 0, "panel_3d_need_video");
        refused(HDR, 1, "rules_not_hdr");
        refused(PICTURE_MODE, 4, "blocked_game");
        refused(LUMENS_MODE, 15, "rules_not_performance");
    }

    private void refused(String read, int value, String reason) {
        Integer before = Vendor.ANSWERS.put(read, value);
        assertThat(String.join(" ", set(ThreeDMode.SBS))).doesNotContain("190(");
        assertThat(answer).isEqualTo(reason);
        if (before == null) Vendor.ANSWERS.remove(read);
        else Vendor.ANSWERS.put(read, before);
    }

    /** Other reads only skip their rule. */
    @Test public void withoutAnAnswerAboutTheVideoNothingIsSent() {
        plays();
        Vendor.lose("620()", 1);
        assertThat(String.join(" ", set(ThreeDMode.SBS))).doesNotContain("190(");
        assertThat(answer).isEqualTo("failed");
        Vendor.lose("175()", 1);
        assertThat(set(ThreeDMode.SBS)).contains("190(2)");
    }

    @Test public void theEndOfTheVideoEndsIt() {
        plays();
        set(ThreeDMode.TB_2D);
        Vendor.ANSWERS.put(FORMAT, 3);
        Vendor.ANSWERS.put(TO_2D, 1);
        run(StereoRun.SETTLE_MS);
        Hal.run((g, g2) -> run.seen(ThreeDMode.read(g.getCurrent3DFormat(), g.is3DTo2DEnabled())));
        settle();
        order();
        run(StereoRun.WATCH_MS);
        assertThat(order()).containsExactly("192()", "193()", "180()").inOrder();
        Vendor.ANSWERS.put(VIDEO, 0);
        run(StereoRun.WATCH_MS);
        assertThat(order()).containsExactly("192()", "193()", "180()", "190(1)").inOrder();
        Vendor.ANSWERS.put(FORMAT, 1);
        run(60_000);
        assertThat(order()).containsExactly("192()", "193()").inOrder();
    }

    /** The vendor's process may come back in the middle of 3D. */
    @Test public void aVendorThatIsAwayDoesNotEndTheWatch() {
        plays();
        set(ThreeDMode.SBS);
        Vendor.ANSWERS.put(FORMAT, 2);
        Hal.run((g, g2) -> run.seen(ThreeDMode.SBS));
        settle();
        Vendor.up = false;
        Vendor.die(false);
        run(3 * StereoRun.WATCH_MS);
        Vendor.up = true;
        Vendor.ANSWERS.put(VIDEO, 0);
        run(60_000);
        assertThat(order()).contains("190(1)");
    }

    /** A film for glasses with "Turn off DBLE in 3D", which has the dynamic black off. */
    private void filmWithoutTheDynamicBlack() {
        Vendor.second = true;
        plays();
        Vendor.keeps("g2 31", "g2 29");
        Vendor.ANSWERS.put("g2 29", 1);
        Vendor.ANSWERS.put("g2 31", 1);
        ContrastHold.install(app);
        Hal.run((g, g2) -> ContrastHold.option3d(true, g, g2));
        settle();
        order();
        set(ThreeDMode.SBS);
        Vendor.ANSWERS.put(FORMAT, 2);
        run(StereoRun.SETTLE_MS);
        Hal.run((g, g2) -> run.seen(ThreeDMode.SBS));
        settle();
        assertThat(Vendor.answer("g2 29")).isEqualTo(0);
    }

    private void filmEnds() {
        set(ThreeDMode.OFF);
        Vendor.ANSWERS.put(FORMAT, 1);
        run(3 * StereoRun.WATCH_MS);
        ContrastHold.install(null);
    }

    /** With "Turn off DBLE in 3D" the dynamic black goes before the glasses, and comes back with the flat picture. */
    @Test public void theDynamicBlackIsOffWhileGlassesAreNeeded() {
        filmWithoutTheDynamicBlack();
        filmEnds();
        assertThat(Vendor.answer("g2 29")).isEqualTo(1);
    }

    /** The user resets his picture settings in the film, and the vendor has the dynamic black off after that. */
    @Test public void afterAResetTheDynamicBlackDoesNotComeBack() {
        for (boolean everywhere : new boolean[] {false, true}) {
            filmWithoutTheDynamicBlack();
            Hal.run((g, g2) -> ContrastHold.blackReset(g, g2, everywhere));
            settle();
            filmEnds();
            assertThat(Vendor.answer("g2 29")).isEqualTo(0);
        }
    }
}
