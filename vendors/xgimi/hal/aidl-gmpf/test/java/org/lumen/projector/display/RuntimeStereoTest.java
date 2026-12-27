// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.core.CoreEvents;
import org.lumen.core.StereoCap;
import org.lumen.moduleapi.CoreProtocol;

/**
 * 3D of the Z9X HB for Lumen Core over a vendor that behaves as the live G0130 did (2026-11-19): enable3D(2 | 3) only with a
 * playing video, the light level raised to 3 by every 3D start (also a refused one) and kept.
 */
final class RuntimeStereoTest {
    private final Vendor vendor = new Vendor();
    private final RuntimeStereo stereo = new RuntimeStereo(vendor);
    private final List<String> told = new ArrayList<>();

    private static final class Vendor implements RuntimeStereo.Vendor {
        int format = 1, hdr, height = 1080, level = 6, osd, kept = RuntimeStereo.NO_LIGHT;
        boolean video = true, refuses, stays, silent, osdRefused, diskFull;
        final List<String> calls = new ArrayList<>();
        private final List<Runnable> steps = new ArrayList<>();
        /** How long the last step waits. */
        long wait;

        private void call(String c) {
            calls.add(c);
            if (silent) throw new IllegalStateException(c);
        }

        @Override public boolean enable3D(int f) {
            call("22(" + f + ")");
            if (f != 1) level = 3;
            if (f != 1 && (refuses || !video) || f == 1 && stays) return false;
            format = f;
            return true;
        }

        @Override public int format() { call("24"); return format; }

        @Override public boolean videoPlaying() { call("10"); return video; }

        @Override public int hdrType() { call("hdr"); return hdr; }

        @Override public int hdmiHeight() { call("height"); return height; }

        @Override public int lightLevel() { call("7"); return level; }

        @Override public void lightLevel(int l) { call("6(" + l + ")"); level = l; }

        @Override public int keptLight() { return kept; }

        @Override public boolean keepLight(int l) {
            if (!diskFull) kept = l;
            return !diskFull;
        }

        @Override public void osdLayout(int layout) {
            calls.add("osd(" + layout + ")");
            if (osdRefused) throw new IllegalStateException("osd");
            osd = layout;
        }

        @Override public void sleep(long ms) { calls.add("sleep " + ms); }

        @Override public void later(Runnable step, long ms) {
            steps.add(step);
            wait = ms;
        }

        /** The step that waits runs; what the vendor was asked. */
        List<String> step() {
            calls.clear();
            steps.remove(0).run();
            return calls;
        }
    }

    private List<String> write(String mode, String answer) throws Exception {
        vendor.calls.clear();
        assertThat(stereo.write(mode)).isEqualTo(answer);
        return List.copyOf(vendor.calls);
    }

    @Test
    void theConditionsAndTheLightLevelComeBeforeTheCall() throws Exception {
        assertThat(stereo.modes()).containsExactly("sbs", "tb").inOrder();
        assertThat(write("sbs", null)).containsExactly("10", "hdr", "height", "24", "7", "22(2)", "sleep 1500", "24", "osd(1)").inOrder();
        assertThat(stereo.read()).isEqualTo("sbs");
        assertThat(vendor.osd).isEqualTo(RuntimeStereo.OSD_SBS);
    }

    @Test
    void offGivesTheLightLevelFromBefore3dBack() throws Exception {
        write("sbs", null);
        assertThat(write("tb", null)).containsExactly("10", "hdr", "height", "22(3)", "sleep 1500", "24", "osd(2)").inOrder();
        assertThat(write("off", null)).containsExactly("24", "22(1)", "sleep 1500", "24", "osd(0)", "7", "6(6)").inOrder();
        assertThat(vendor.level).isEqualTo(6);
        assertThat(write("off", null)).containsExactly("24");               // nothing to end
    }

    /** The vendor keeps the light of 3D over a power cut, so 3D begins only when the level from before it is on disk. */
    @Test
    void without3dWhenTheLightCannotBeKept() throws Exception {
        vendor.diskFull = true;
        assertThat(write("sbs", CoreProtocol.STEREO_VENDOR)).doesNotContain("22(2)");
        assertThat(vendor.level).isEqualTo(6);
        assertThat(vendor.format).isEqualTo(1);
        vendor.diskFull = false;
        write("sbs", null);
        assertThat(vendor.kept).isEqualTo(6);
    }

    /** Every level that the light has, the lowest and the full one too. */
    @Test
    void everyLevelComesBack() throws Exception {
        for (int level = 1; level <= 10; level++) {
            vendor.level = level;
            write("sbs", null);
            write("off", null);
            assertThat(vendor.level).isEqualTo(level);
        }
        vendor.level = 11;                                                  // no level that anybody can set
        write("sbs", null);
        assertThat(write("off", null)).containsNoneOf("6(11)", "7");
    }

    /** A refused call still raises the light, so the vendor's own conditions are asked first. */
    @Test
    void whatTheVendorWouldRefuseIsNotSent() throws Exception {
        vendor.height = 2160;
        assertThat(write("tb", CoreProtocol.STEREO_UHD)).containsExactly("10", "hdr", "height").inOrder();
        vendor.hdr = 1;
        assertThat(write("tb", CoreProtocol.STEREO_HDR)).containsExactly("10", "hdr").inOrder();
        vendor.video = false;
        assertThat(write("tb", CoreProtocol.STEREO_NO_VIDEO)).containsExactly("10");
        assertThat(write("frame_packing", CoreProtocol.STEREO_NOT_A_MODE)).isEmpty();
        assertThat(write("cube", CoreProtocol.STEREO_NOT_A_MODE)).isEmpty();
    }

    @Test
    void aRefusedStartPutsTheRaisedLightBack() throws Exception {
        vendor.refuses = true;
        assertThat(write("sbs", CoreProtocol.STEREO_VENDOR)).containsAtLeast("22(2)", "24", "7", "6(6)").inOrder();
        assertThat(vendor.level).isEqualTo(6);
        assertThat(vendor.osd).isEqualTo(RuntimeStereo.OSD_FLAT);
        assertThat(vendor.steps).isEmpty();
    }

    @Test
    void anotherModeThatDoesNotStartEndsTheOldOne() throws Exception {
        write("sbs", null);
        vendor.refuses = true;
        assertThat(write("tb", CoreProtocol.STEREO_VENDOR)).containsAtLeast("22(3)", "22(1)", "6(6)").inOrder();
        assertThat(vendor.format).isEqualTo(1);
    }

    /** The vendor keeps 3D for ever, and its light level with it. */
    @Test
    void theEndOfTheVideoEndsItAndCoreHearsOfIt() throws Exception {
        stereo.listen(told::add);
        write("sbs", null);
        assertThat(vendor.step()).containsExactly("24", "10").inOrder();
        vendor.video = false;
        assertThat(vendor.wait).isEqualTo(stereo.readMs());
        assertThat(vendor.step()).containsExactly("24", "10", "22(1)").inOrder();
        assertWithMessage("the light comes back as soon as the vendor has switched").that(vendor.wait).isEqualTo(StereoRun.SETTLE_MS);
        assertThat(told).isEmpty();
        assertThat(vendor.step()).containsExactly("24", "osd(0)", "7", "6(6)").inOrder();
        assertThat(told).containsExactly("off");
        assertThat(vendor.steps).isEmpty();
    }

    /** The vendor does not take Off after the video: it is asked again with each look, for the light stays raised until then. */
    @Test
    void anOffThatIsRefusedIsAskedAgain() throws Exception {
        write("sbs", null);
        vendor.video = false;
        vendor.stays = true;
        for (int look = 0; look < 3; look++) assertThat(vendor.step()).containsExactly("24", "10", "22(1)").inOrder();
        vendor.stays = false;
        vendor.step();
        assertThat(vendor.step()).contains("6(6)");
    }

    @Test
    void anInputThatEnded3dGivesTheLightAndTheFlatMenusBack() throws Exception {
        stereo.listen(told::add);
        write("tb", null);
        vendor.format = 1;
        assertThat(vendor.step()).containsExactly("24", "osd(0)", "7", "6(6)").inOrder();
        assertThat(told).containsExactly("off");
    }

    @Test
    void aVendorThatIsAwayGetsTheLightBackLater() throws Exception {
        write("sbs", null);
        vendor.silent = true;
        assertThat(vendor.step()).containsExactly("24");
        vendor.silent = false;
        vendor.format = 1;
        assertThat(vendor.step()).contains("6(6)");
    }

    /** The menus' layout is a property that only a permissive system lets the app write. */
    @Test
    void aRefusedLayoutOfTheMenusKeepsNothingElseBack() throws Exception {
        vendor.osdRefused = true;
        write("sbs", null);
        assertThat(write("off", null)).containsAtLeast("22(1)", "6(6)").inOrder();
        assertThat(vendor.steps).hasSize(1);
        vendor.step();
        assertThat(vendor.steps).isEmpty();
    }

    /** The plug was pulled in 3D: the vendor starts without it, and with the light that it had raised. */
    @Test
    void theNextStartGivesTheLightBack() throws Exception {
        vendor.level = 2;
        write("sbs", null);
        vendor.format = 1;
        assertThat(vendor.level).isEqualTo(3);
        new RuntimeStereo(vendor).sync();
        assertThat(vendor.level).isEqualTo(2);
        vendor.level = 9;
        new RuntimeStereo(vendor).sync();
        assertWithMessage("once").that(vendor.level).isEqualTo(9);
    }

    /** The app before this one died in 3D. */
    @Test
    void anAppThatStartsPutsTheMenusRight() {
        vendor.osd = RuntimeStereo.OSD_TB;
        stereo.sync();
        assertThat(vendor.osd).isEqualTo(RuntimeStereo.OSD_FLAT);
        vendor.format = 3;
        stereo.sync();
        assertThat(vendor.osd).isEqualTo(RuntimeStereo.OSD_TB);
        vendor.video = false;
        assertThat(vendor.step()).contains("22(1)");
    }

    @Test
    void aModuleThatStopsTakesItsModeAlong() throws Exception {
        CoreEvents events = new CoreEvents();
        StereoCap cap = new StereoCap(stereo, null, events, () -> 0);
        Object module = "module";
        assertThat(cap.call(CoreProtocol.STEREO_SET, Map.of(CoreProtocol.KEY_VALUE, "tb"), module).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        assertThat(List.of(cap.verbs())).doesNotContain(CoreProtocol.STEREO_RECEIVER);
        cap.clientGone(module);
        assertThat(vendor.format).isEqualTo(1);
        assertThat(vendor.level).isEqualTo(6);
        assertThat(events.seq()).isAtLeast(2);
    }

    /** The module dies while the vendor does not answer: the 3D stays its own debt, and goes off with the next try, the light with it. */
    @Test
    void whatAModuleLeavesGoesOffWhenTheVendorAnswersAgain() throws Exception {
        List<Runnable> tries = new ArrayList<>();
        StereoCap cap = new StereoCap(stereo, null, new CoreEvents(), () -> 0, (job, afterMs) -> {
            if (afterMs == 0) job.run();
            else tries.add(job);
        });
        cap.call(CoreProtocol.STEREO_SET, Map.of(CoreProtocol.KEY_VALUE, "tb"), "module");
        vendor.silent = true;
        cap.clientGone("module");
        assertThat(vendor.format).isEqualTo(3);
        vendor.silent = false;
        assertThat(tries).hasSize(1);
        tries.remove(0).run();
        assertThat(vendor.format).isEqualTo(1);
        assertThat(vendor.level).isEqualTo(6);
        assertThat(tries).isEmpty();
    }
}
