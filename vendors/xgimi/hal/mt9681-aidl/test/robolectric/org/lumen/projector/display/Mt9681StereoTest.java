// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.os.SystemClock;

import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Model;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.Mt9681Unit;
import org.lumen.projector.hal.FakeVendor;

/** 3D on an MT9681 projector from its row to the vendor: every mode one call, the stock's refusals in the stock's order, and the end with the video. */
public final class Mt9681StereoTest extends Mt9681Evening {
    private static final FeatureId ROW = FeatureId.PICTURE_3D;
    private static final Map<String, String> CALLS = Map.of("off", "enable3D 1", "sbs", "enable3D 2", "tb", "enable3D 3", "frame_packing", "enable3D 4",
            "sbs_2d", "enable3DTo2D 2", "tb_2d", "enable3DTo2D 3");
    private static final int GAME_PICTURE = 4, HIGH_FRAME_RATE = 4;

    /** What the stock looks at before a mode, in its order, and its word for each. */
    private enum Rule {
        PICTURE(Mt9681Stereo.R_GAME), GAME(Mt9681Stereo.R_GAME), VIDEO(Mt9681Stereo.R_NO_VIDEO), SIZE(Mt9681Stereo.R_4K), HDR(Mt9681Stereo.R_HDR),
        TIMING(Mt9681Stereo.R_HIGH_FPS), HDMI_120(Mt9681Stereo.R_HDMI_120);

        final String word;

        Rule(String word) { this.word = word; }
    }

    private void breaks(Rule r) {
        switch (r) {
            case PICTURE: pictureMode(GAME_PICTURE); break;
            case GAME: game(ON, 1); break;
            case VIDEO: FakeVendor.answers("isVideoPlaying", 0); break;
            case SIZE: FakeVendor.answers("is3DFormatSupported", 0); break;
            case HDR: content(HDR10); break;
            case TIMING: FakeVendor.answersStruct("getOutputTimingInfo", HIGH_FRAME_RATE, 3840, 2160, 6, 3840, 2160, 120); break;
            default:
                input(3);
                hdmiPicture(1920, 1080, 12_000);
        }
    }

    @Test public void everyModeIsOneCallAndReadBackAfterTheBlackFrame() {
        everyModelWith(ROW, m -> {
            List<String> modes = Model.of(m).menu.options(ROW);
            assertWithMessage(m).that(modes).containsAtLeast("sbs", "tb", "sbs_2d", "tb_2d", "off");
            for (int i = modes.size() - 1; i >= 0; i--) {                             // Off, which stands first, is the last one
                long before = SystemClock.uptimeMillis();
                Result r = choose(ROW, modes.get(i));
                assertWithMessage(m).that(SystemClock.uptimeMillis() - before).isAtLeast(StereoRun.SETTLE_MS);
                assertWithMessage(m).that(r.after.get(ROW)).isEqualTo(modes.get(i));
                done(m + " " + modes.get(i), r, CALLS.get(modes.get(i)));
            }
        });
    }

    @Test public void aModeThatTheTreeDoesNotHaveIsNotSent() {
        on("g0155");
        failed("frame packing", choose(ROW, "frame_packing"));
        failed("side", choose(ROW, "side"));
        FakeVendor.answers("getCurrent3DFormat", 4);
        assertWithMessage("no option, and the row stays open: Off has to be there").that(shows(ROW)).isEmpty();
    }

    @Test public void whatTheVendorShowsIsRead() {
        on("g0111");
        Object[][] kept = {{0, 1, "off"}, {1, 0, "off"}, {1, 1, "off"}, {2, 0, "sbs"}, {2, 1, "sbs_2d"}, {3, 0, "tb"}, {3, 1, "tb_2d"}, {4, 0, "frame_packing"}, {4, 1, "frame_packing"},
                {6, 0, "off"}};
        for (Object[] k : kept) {
            FakeVendor.answers("getCurrent3DFormat", (int) k[0]);
            FakeVendor.answers("is3DTo2DEnabled", (int) k[1]);
            assertWithMessage(k[0] + " " + k[1]).that(shows(ROW)).isEqualTo(k[2]);
        }
        FakeVendor.loses("getCurrent3DFormat", true);
        assertThat(shows(ROW)).isNull();
    }

    @Test public void aVendorThatDoesNotStartItIsBelieved() {
        on("g0111");
        FakeVendor.answers("enable3D 3", 0);
        FakeVendor.effect = null;
        Result r = choose(ROW, "tb");
        failed("", r, "enable3D 3");
        assertThat(r.after.get(ROW)).isEqualTo("off");
    }

    @Test public void theFirstReasonOfTheStockIsTheOneThatIsSaid() {
        for (String m : List.of("g0111", "g0155", "h0062")) {
            for (Rule first : Rule.values()) {
                on(m);
                breaks(first);
                refused(m + " " + first, choose(ROW, "sbs"), first.word);
                for (Rule later : Rule.values()) if (later.ordinal() > first.ordinal()) breaks(later);
                Result r = choose(ROW, "tb");
                assertWithMessage(m + " " + first).that(r.note.title).isEqualTo("@" + Mt9681Stereo.TITLE);
                refused(m + " " + first + " and the later ones", r, first.word);
            }
        }
    }

    @Test public void offIsNeverRefusedAndAsksForNothing() {
        on("g0111");
        choose(ROW, "sbs");
        for (Rule r : Rule.values()) breaks(r);
        FakeVendor.asked();
        ask(ROW, "off");
        assertThat(FakeVendor.asked()).containsExactly("enable3D 1");
    }

    /** Chooses it, and looks before the menu reads again. */
    private void ask(FeatureId row, String value) {
        menu.setConfirmed(row, value, r -> { });
        Mt9681Unit.settle();
    }

    @Test public void theFrameRateCountsOnlyOnHdmiAndAboveNinetyFive() {
        on("g0111");
        hdmiPicture(1920, 1080, 12_000);
        assertThat(choose(ROW, "sbs").kind).isEqualTo(ResultKind.DONE);
        on("g0111");
        input(HDMI_2);
        hdmiPicture(1920, 1080, 9_500);
        assertThat(choose(ROW, "sbs").kind).isEqualTo(ResultKind.DONE);
        on("g0111");
        input(HDMI_2);
        hdmiPicture(1920, 1080, 9_501);
        refused("95.01 Hz", choose(ROW, "sbs"), Mt9681Stereo.R_HDMI_120);
    }

    @Test public void aReasonThatCannotBeReadIsNone() {
        on("g0111");
        for (Rule r : Rule.values()) breaks(r);
        for (String lost : new String[] {"getPictureMode", "getGameModeProp", "isVideoPlaying", "is3DFormatSupported", "getHdrType", "getOutputTimingInfo", "getCurrentInputSource"}) {
            FakeVendor.loses(lost, true);
        }
        choose(ROW, "tb");
        assertThat(sentOf("enable3D")).contains("enable3D 3");
    }

    /** No vendor turns 3D off by itself: whoever goes back to the menu of an app would see it doubled. */
    @Test public void theEndOfTheVideoIsTheEndOf3d() {
        on("g0111");
        choose(ROW, "sbs");
        sent();
        pass(3 * StereoRun.WATCH_MS);
        assertThat(sent()).isEmpty();
        FakeVendor.loses("isVideoPlaying", true);
        pass(3 * StereoRun.WATCH_MS);
        assertWithMessage("a lost read is no end").that(sent()).isEmpty();
        FakeVendor.loses("isVideoPlaying", false);
        FakeVendor.answers("isVideoPlaying", 0);
        pass(2 * StereoRun.WATCH_MS);
        assertThat(sent()).containsExactly("enable3D 1");
        assertThat(shows(ROW)).isEqualTo("off");
        pass(5 * StereoRun.WATCH_MS);
        assertThat(sent()).isEmpty();
    }
}
