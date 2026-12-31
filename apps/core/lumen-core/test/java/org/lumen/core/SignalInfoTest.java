// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.signal.HdmiRxInfo;
import org.lumen.signal.Need;
import org.lumen.signal.Rate;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalItems;
import org.lumen.signal.Sim;

/**
 * What a module hears of the signal on a real model: the rows of the model as they are shipped (signal.tsv), a reader that
 * has every HAL item and, as every reader, not the receiver, and a simulated projector behind them (Sim).
 */
final class SignalInfoTest {
    private static final Object MODULE = "module";

    /** The model line {@code name} with 2160p60 YUV 4:2:2 10 bit HDR10 on HDMI 1, whose MStar port is {@code mstar}. */
    private static Sim model(String name, int mstar) throws Exception {
        Sim s = new Sim("x50".equals(name) ? SignalItems.rows(table("mt9681"), table(name)) : table(name));
        s.input(3840, 2160, 5990);
        s.unit.hdrType = 1;
        s.unit.vrr = false;
        s.unit.allm = true;
        s.unit.game = false;
        s.unit.range = "auto";
        s.report = Sim.report(mstar, 3840, 2160, HdmiRxInfo.YUV422, 10);
        s.report.colorimetry = HdmiRxInfo.BT2020;
        s.report.eotf = 2;
        s.report.maxCll = 1000;
        s.waits = 500;
        return s;
    }

    private static String table(String name) throws Exception { return Files.readString(Paths.get(System.getProperty("signal." + name))); }

    private static Map<String, Object> info(Sim s) throws Exception { return SignalInfo.of(s.state, MODULE, 1_500); }

    @Test void theAnswerIsWhatTheSignalPanelShows() throws Exception {
        Sim s = model("z9x", 2);
        Map<String, Object> m = info(s);
        assertThat(m).containsAtLeast("port", 1, "width", 3840, "height", 2160, "rate_centi", 5994, "rate_milli", 59940);
        assertThat(m).containsAtLeast("hdr_type", 1, "hdr", "hdr_hdr10", "vrr", false, "allm", true, "game", false, "range", "auto");
        assertThat(m).containsEntry("android_centi", 6000);
        assertThat(m).containsAtLeast("chip_width", 0, "chip_height", 0, "chip_rate_centi", 0);
        assertWithMessage("there is no film and no local timing over HDMI").that(m.keySet()).containsNoneOf("video_milli", "panel_hz");
        m = info(s);                                          // the receiver's own report comes with a later answer
        assertThat(m).containsAtLeast("format", "yuv422", "depth", 10, "colorimetry", "bt2020", "quant", "full", "eotf", 2,
                "max_cll", 1000);
        assertThat(m.keySet()).containsNoneOf("master_max", "master_min", "max_fall");
    }

    /** D2: the old answer said 240 Hz for a film at 24 frames a second. */
    @Test void aFilmOfAnAppHasItsOwnRate() throws Exception {
        Sim s = new Sim("hdmi_info\t122\tn\nhdr\t78\tn\nvideo\t122\tn\npanel\t57\tn\n");
        s.port = 0;
        s.input(3840, 2160, 24000);
        s.unit.hdrType = 1;
        s.unit.videoRate = Rate.milli(24000);
        s.unit.panelRate = Rate.wholeHz(120);
        s.film = "org.example.player/1";
        s.waits = 1_000;
        info(s);
        info(s);
        Map<String, Object> m = info(s);
        assertThat(m).containsAtLeast("port", 0, "width", 0, "height", 0, "rate_centi", 0);
        assertThat(m).containsAtLeast("video_milli", 24000, "panel_hz", 120, "hdr", "hdr_hdr10");
        assertThat(m).doesNotContainKey("rate_milli");
    }

    /** A new rate that waits for its confirmation, and moving reads under VRR: the number of the last read, never an old one. */
    @Test void aModuleAlwaysHasANumberWhileThereIsASignal() throws Exception {
        Sim s = model("z9x", 2);
        s.unit.vrr = true;
        s.waits = 100;
        info(s);
        s.input(3840, 2160, 9700);
        s.run(3_000);
        assertThat(info(s)).containsEntry("rate_centi", 9700);
        s.input(0, 0, 0);
        s.run(3_000);
        Map<String, Object> m = info(s);
        assertThat(m).containsAtLeast("width", 0, "rate_centi", 0);
        assertThat(m).doesNotContainKey("rate_milli");
    }

    /** The vendor's kind missed the HDR packet (a tester's X50 with a signal generator): one kind for the panel and for modules. */
    @Test void theReceiversHdrPacketCountsHereToo() throws Exception {
        Sim s = model("x50", 2);
        s.unit.hdrType = 0;
        assertThat(info(s)).containsEntry("hdr", "hdr_sdr");
        assertThat(info(s)).containsAtLeast("hdr", "hdr_hdr10", "hdr_type", 1);
    }

    @Test void aVendorThatDoesNotAnswerLeavesThePort() throws Exception {
        Sim s = model("z9x", 2);
        s.dead = true;
        Map<String, Object> m = info(s);
        assertThat(m).containsAtLeast("port", 1, "width", 0, "rate_centi", 0);
        assertThat(m.keySet()).containsNoneOf("hdr_type", "hdr", "allm", "game", "range");
    }

    // ---------------------------------------------------------------- D1: the receiver for 3D and Auto colour space

    /** What a frame packed 3D source announces reaches the module, on every line whose rows have the receiver. */
    @Test void theReceivers3dFacts() throws Exception {
        for (Object[] line : new Object[][] {{"z9x", 2, 1_000L, true}, {"hb", 0, 2_000L, false}, {"x50", 2, 1_000L, true}}) {
            Sim s = model((String) line[0], (Integer) line[1]);
            s.report = Sim.report((Integer) line[1], 1920, 2205, HdmiRxInfo.RGB, 8);
            s.report.structure = 0;
            StereoReceiver r = new StereoReceiver(() -> s.state);
            StereoCap.Reading x = r.read();
            assertWithMessage("%s", line[0]).that(x).isNotNull();
            assertThat(new int[] {x.port(), x.width(), x.height(), x.structure()}).isEqualTo(new int[] {(Integer) line[1], 1920, 2205, 0});
            assertThat(r.minMs()).isEqualTo(line[2]);
            assertWithMessage("%s: a report on a timer", line[0]).that(r.periodic()).isEqualTo(line[3]);
            assertWithMessage("no vendor call").that(s.calls).isEmpty();
            s.port = 0;
            assertWithMessage("%s: nothing over the apps", line[0]).that(r.read()).isNull();
        }
        StereoReceiver play6 = new StereoReceiver(() -> plain("play6"));
        assertWithMessage("a model without the bridge").that(play6.read()).isNull();
        assertThat(new StereoReceiver(() -> null).read()).isNull();
    }

    private static org.lumen.signal.SignalState plain(String name) {
        try {
            return model(name, 0).state;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** Offered on the lines whose picture page has the control and whose rows have the receiver, as the API says. */
    @Test void theColourSpaceLabelOfTheReceiver() throws Exception {
        for (String line : new String[] {"z9x", "hb"}) {
            Sim s = model(line, "hb".equals(line) ? 0 : 2);
            assertThat(ColorSpaceFacts.labelled(s.state, true)).isTrue();
            assertWithMessage("%s: without its own control there is nothing to steer", line)
                    .that(ColorSpaceFacts.labelled(s.state, false)).isFalse();
            ColorSpaceCap.Facts f = ColorSpaceFacts.read(s.state, true);
            assertThat(f.port).isEqualTo(1);
            assertThat(f.present).isTrue();
            assertThat(f.hdrType).isEqualTo(1);
            assertThat(f.game).isFalse();
            assertWithMessage("%s: BT.2020", line).that(f.label).isEqualTo(1);
        }
        assertThat(ColorSpaceFacts.labelled(plain("play6"), true)).isFalse();
        assertThat(ColorSpaceFacts.labelled(null, true)).isFalse();
    }

    @Test void aLabelOnlyFromThisInputAndThisPicture() throws Exception {
        Sim s = model("z9x", 0);
        assertWithMessage("another port's report").that(ColorSpaceFacts.read(s.state, true).label).isNull();
        s = model("z9x", 2);
        s.report.width = 1920;
        s.report.height = 1080;
        assertWithMessage("another picture's").that(ColorSpaceFacts.read(s.state, true).label).isNull();
        s = model("z9x", 2);
        s.port = 0;
        ColorSpaceCap.Facts f = ColorSpaceFacts.read(s.state, true);
        assertThat(f.port).isEqualTo(0);
        assertThat(f.present).isFalse();
        assertWithMessage("the player and the home screen are never read").that(s.calls).isEmpty();
    }

    /** Where the stock has the label call the receiver is not asked for it. */
    @Test void theVendorsLabelFirst() throws Exception {
        Sim s = model("x50", 2);
        s.unit.colorSpaceCode = 2;
        assertThat(s.state.items()).contains(SignalItem.COLOR_SPACE);
        assertThat(ColorSpaceFacts.read(s.state, false).label).isEqualTo(2);
        assertThat(s.asks).isEmpty();
    }

    /** Auto looks at the label alone every ten seconds, also while a game runs: that may cost the vendor one call, and none where nothing can come of it. */
    @Test void aLookAtTheLabelAloneIsOneCall() throws Exception {
        Sim s = model("x50", 2);
        s.unit.colorSpaceCode = 3;
        assertThat(ColorSpaceFacts.labels(s.state)).isTrue();
        ColorSpaceCap.Facts f = ColorSpaceFacts.label(s.state);
        assertThat(f.port).isEqualTo(1);
        assertThat(f.label).isEqualTo(3);
        assertThat(s.calls.stream().map(c -> c.item).toList()).containsExactly(SignalItem.COLOR_SPACE);
        s.run(10_000);
        s.unit.colorSpaceCode = 1;
        assertWithMessage("no event told of the other label").that(ColorSpaceFacts.label(s.state).label).isEqualTo(1);
        assertThat(s.calls).hasSize(2);
        s.run(10_000);
        s.port = 0;
        assertThat(ColorSpaceFacts.label(s.state).port).isEqualTo(0);
        assertWithMessage("over the apps").that(s.calls).hasSize(2);
        s.port = 1;
        s.state.lease(MODULE, Need.of(4_000, SignalItem.COLOR_SPACE));
        s.run(1_000);
        assertThat(s.calls).hasSize(3);
        assertThat(ColorSpaceFacts.label(s.state).label).isEqualTo(1);
        assertWithMessage("the signal panel or another module keeps it fresh").that(s.calls).hasSize(3);
        assertWithMessage("a report of the receiver is no look every ten seconds").that(ColorSpaceFacts.labels(model("z9x", 2).state)).isFalse();
        assertThat(ColorSpaceFacts.labels(null)).isFalse();
        assertThat(ColorSpaceFacts.label(null).port).isEqualTo(0);
    }

    /** An input that goes in the middle of the look: the label is not told as the one of the input before. */
    @Test void anInputSwitchedInTheMiddleOfALookAtTheLabel() throws Exception {
        Sim s = model("x50", 2);
        s.unit.colorSpaceCode = 3;
        s.later(() -> s.port = 2, 5);
        ColorSpaceCap.Facts f = ColorSpaceFacts.label(s.state);
        assertThat(f.port).isEqualTo(1);
        assertThat(f.label).isNull();
    }

    /** The module looks twice, 500 ms apart: the second look is a new report on a Z9X and the same one on the costly HB. */
    @Test void twoLooks() throws Exception {
        for (Object[] line : new Object[][] {{"z9x", 2, 2}, {"hb", 0, 1}}) {
            Sim s = model((String) line[0], (Integer) line[1]);
            s.waits = 500;                                    // the module's pause runs in the calls
            assertThat(ColorSpaceFacts.read(s.state, true).label).isEqualTo(1);
            assertThat(s.dumps).hasSize(1);
            assertThat(ColorSpaceFacts.read(s.state, true).label).isEqualTo(1);
            assertWithMessage("%s", line[0]).that(s.dumps).hasSize((Integer) line[2]);
        }
    }

    @Test void whatOnlySomeInputsSay() throws Exception {
        Sim s = model("x50", 2);
        s.unit.interlaced = true;
        s.unit.dvi = false;
        s.unit.hdrType = 2;
        s.unit.dvMode = 1;
        assertThat(info(s)).containsAtLeast("interlaced", true, "dvi", false, "dv_mode", 1);
    }

    private static Map<String, Object> named(Sim s, String... want) throws Exception { return SignalInfo.named(s.state, want, 1_500); }

    /** Lumen HDR pauses for it: a yes, a no, and nothing where the vendor is silent or the model has no HGiG. */
    @Test void hgigOfTheGameMenu() throws Exception {
        for (Boolean says : new Boolean[] {true, false, null}) {
            Sim s = model("x50", 2);
            s.unit.hgig = says;
            Map<String, Object> m = named(s, "hgig");
            assertWithMessage("%s", says).that(m.get("hgig")).isEqualTo(says);
            assertWithMessage("%s", says).that(m.containsKey("hgig")).isEqualTo(says != null);
            assertThat(m).containsEntry("port", 1);
        }
        Sim play6 = model("play6", 0);
        play6.unit.hgig = true;
        assertThat(named(play6, "hgig", "nobody_knows")).doesNotContainKey("hgig");
        assertThat(play6.calls).isEmpty();
    }

    /** Lumen HDR looks every few seconds as long as a film runs: one call of the vendor each time, nothing in between and no report of the receiver. */
    @Test void whatIsNamedIsAllThatIsRead() throws Exception {
        Sim s = model("x50", 2);
        for (int look = 1; look <= 10; look++) {
            s.unit.hgig = look % 2 == 0;
            assertThat(named(s, "hgig")).containsEntry("hgig", look % 2 == 0);
            s.run(4_000);
            assertThat(s.calls.stream().map(c -> c.item)).containsExactlyElementsIn(java.util.Collections.nCopies(look, SignalItem.HGIG));
        }
        assertThat(s.asks).isEmpty();
        info(s);
        assertWithMessage("nor does it cost those who want the rest").that(s.calls.stream().skip(10).map(c -> c.item)).doesNotContain(SignalItem.HGIG);
    }

    /** The receiver's report names what it does not know with 0, but 0 is a real transfer: SDR. */
    @Test void aReportWithoutItsNumbers() throws Exception {
        Sim s = model("z9x", 2);
        s.report.depth = 0;
        s.report.eotf = 0;
        s.report.maxCll = 0;
        info(s);
        Map<String, Object> m = info(s);
        assertThat(m).containsAtLeast("format", "yuv422", "eotf", 0);
        assertThat(m.keySet()).containsNoneOf("depth", "max_cll");
        s = model("z9x", 2);
        s.report.eotf = -1;                                   // no HDR packet at all
        info(s);
        assertThat(info(s)).doesNotContainKey("eotf");
    }

    /** A module that asks every second for some minutes: a report a minute, but one for the whole signal where it stalls the picture. */
    @Test void howOftenTheReceiverIsAsked() throws Exception {
        for (Object[] line : new Object[][] {{"z9x", 2, 4}, {"hb", 0, 1}}) {
            Sim s = model((String) line[0], (Integer) line[1]);
            for (long start = s.now(); s.now() - start < 200_000; ) {
                info(s);
                s.run(1_000);
            }
            assertWithMessage("%s", line[0]).that(s.dumps.size()).isEqualTo(line[2]);
        }
    }

    @Test void noColourSpaceWithoutAPicture() throws Exception {
        Sim s = model("z9x", 2);
        s.input(0, 0, 0);
        ColorSpaceCap.Facts f = ColorSpaceFacts.read(s.state, true);
        assertThat(f.port).isEqualTo(1);
        assertThat(f.present).isFalse();
        assertThat(f.label).isNull();
        assertWithMessage("there is nothing to report").that(s.asks).isEmpty();
    }

    /** The user switches while the vendor still answers: the facts of the other input are not told as those of this one. */
    @Test void anInputSwitchedInTheMiddleOfALook() throws Exception {
        Sim s = model("z9x", 2);
        s.later(() -> s.port = 2, 5);
        ColorSpaceCap.Facts f = ColorSpaceFacts.read(s.state, true);
        assertThat(f.port).isEqualTo(1);
        assertThat(f.present).isFalse();
        assertThat(f.hdrType).isNull();
    }

    @Test void aReceiverWithoutAPictureHasNoReading() throws Exception {
        Sim s = model("z9x", 2);
        s.report.width = 0;
        s.report.height = 0;
        assertThat(new StereoReceiver(() -> s.state).read()).isNull();
    }
}
