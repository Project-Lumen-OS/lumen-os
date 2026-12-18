// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;

/** The edges the first PIT run of this module found untested: exact limits, empty input, the second call. */
class EdgeTest {

    @Test
    void toggleRemembersAPinnedPanelClosedByHand() {
        PanelToggle t = new PanelToggle();
        assertWithMessage("not pinned at first").that(t.pinned()).isFalse();
        assertThat(t.pin(true, true)).isEqualTo(PanelMode.COMPACT);
        t.press();
        assertThat(t.press()).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("closed by OK: the pin does not bring it back")
                .that(t.pinTick(true, 0)).isEqualTo(PanelMode.HIDDEN);
    }

    @Test
    void togglePinLeavesExactlyAfterItsTime() {
        PanelToggle t = new PanelToggle();
        t.pin(true, true);
        t.pinTick(false, 100);
        assertThat(t.pinTick(false, 100 + PanelToggle.PIN_LEAVE_MS - 1)).isEqualTo(PanelMode.COMPACT);
        assertThat(t.pinTick(false, 100 + PanelToggle.PIN_LEAVE_MS)).isEqualTo(PanelMode.HIDDEN);
        PanelToggle z = new PanelToggle();
        z.pin(true, true);
        z.pinTick(false, 0);
        assertWithMessage("gone from time 0 on").that(z.pinTick(false, PanelToggle.PIN_LEAVE_MS))
                .isEqualTo(PanelMode.HIDDEN);
    }

    @Test
    void budgetWindowFreesExactlyAfterOneSecond() {
        SignalBudget b = new SignalBudget(EnumSet.allOf(SignalItem.class));
        assertThat(b.due(0, PanelMode.DETAIL, true)).hasSize(SignalBudget.MAX_PER_SECOND);
        assertThat(b.due(SignalBudget.WINDOW_MS - 1, PanelMode.DETAIL, true)).isEmpty();
        assertThat(b.due(SignalBudget.WINDOW_MS, PanelMode.DETAIL, true)).isNotEmpty();
    }

    @Test
    void placeEdges() {
        int right = SignalPlace.SCREEN_W - SignalPlace.SAFE_X;
        assertThat(SignalPlace.card(200)[0]).isEqualTo(right - SignalPlace.CARD_W);
        assertThat(SignalPlace.sheet()[0]).isEqualTo(right - SignalPlace.SHEET_W);
        int bottom = SignalPlace.SCREEN_H - SignalPlace.SAFE_Y;
        assertWithMessage("on the safe lines").that(SignalPlace.safe(new int[] {SignalPlace.SAFE_X, SignalPlace.SAFE_Y,
                right, bottom})).isTrue();
        assertThat(SignalPlace.safe(new int[] {SignalPlace.SAFE_X - 1, SignalPlace.SAFE_Y, right, bottom})).isFalse();
        assertThat(SignalPlace.safe(new int[] {SignalPlace.SAFE_X, SignalPlace.SAFE_Y - 1, right, bottom})).isFalse();
        assertThat(SignalPlace.safe(new int[] {SignalPlace.SAFE_X, SignalPlace.SAFE_Y, right + 1, bottom})).isFalse();
        assertThat(SignalPlace.safe(new int[] {SignalPlace.SAFE_X, SignalPlace.SAFE_Y, right, bottom + 1})).isFalse();
    }

    @Test
    void lookChipPerTheme() {
        Palette light = Palette.of(false);
        assertThat(SignalLook.of(light).chip).isEqualTo(light.pill);
        assertThat(SignalLook.of(Palette.of(true)).chip).isEqualTo(Theme.Color.WHITE_TINT_OVERLAY_SIGNAL_LOOK);
    }

    @Test
    void portsEdges() {
        int[] none = SignalItems.ports(null);
        assertThat(none).hasLength(5);
        for (int p : none) assertThat(p).isEqualTo(-1);
        int[] p = SignalItems.ports("hdmi_format\tports=1:0,4:3");
        assertWithMessage("the lowest and highest input and chip port").that(p).isEqualTo(new int[] {-1, 0, -1, -1, 3});
        assertThat(SignalItems.port(p, 4)).isEqualTo(3);
        assertWithMessage("an input past the table").that(SignalItems.port(p, p.length)).isEqualTo(-1);
    }

    @Test
    void packetLayoutEdges() {
        int[] b = {7, 8, 9};
        assertWithMessage("byte 0").that(PacketLayout.HEADER_PAD.header(b, 0)).isEqualTo(7);
        assertWithMessage("past the end").that(PacketLayout.HEADER_PAD.header(b, b.length)).isEqualTo(-1);
        assertWithMessage("no header bytes in this layout").that(PacketLayout.FROM_PB1.header(b, 1)).isEqualTo(-1);
    }

    @Test
    void judderUnknownWithoutARateOrItsStep() {
        assertThat(Judder.of(6000, 10, 0, 100)).isEqualTo(Judder.UNKNOWN);
        assertThat(Judder.of(6000, 0, 6000, 100)).isEqualTo(Judder.UNKNOWN);
        assertThat(Judder.of(6000, 10, 6000, 0)).isEqualTo(Judder.UNKNOWN);
        assertWithMessage("a source read no larger than its step").that(Judder.of(10, 10, 6000, 100))
                .isEqualTo(Judder.UNKNOWN);
    }

    @Test
    void judderRangesOfTheReads() {
        assertWithMessage("23.9 read in 0.1 Hz on a chip reading 24").that(Judder.of(2390, 10, 2400, 100))
                .isEqualTo(Judder.SMOOTH);
        assertWithMessage("23.976 on a chip cut down to 23").that(Judder.of(2390, 10, 2300, 100))
                .isEqualTo(Judder.SMOOTH);
        assertWithMessage("5 x 23.80 = 119.00 just inside a chip read of 118").that(Judder.of(2390, 10, 11800, 100))
                .isEqualTo(Judder.SMOOTH);
        assertWithMessage("23.99 at the top of the chip's 23.976 read").that(Judder.of(2400, 1, 2397, 1))
                .isEqualTo(Judder.SMOOTH);
        assertWithMessage("24.97 at the bottom of the chip's 24.975 read").that(Judder.of(2487, 10, 2497, 1))
                .isEqualTo(Judder.SMOOTH);
    }

    @Test
    void valuesInputAndChange() {
        SignalValues v = new SignalValues();
        v.width = 1920;
        v.height = 1080;
        assertWithMessage("no rate").that(v.hasInput()).isFalse();
        v.measuredCenti = 6000;
        assertWithMessage("a measured rate only").that(v.hasInput()).isTrue();
        v.measuredCenti = 0;
        v.rateCenti = 6000;
        assertThat(v.hasInput()).isTrue();
        v.width = 0;
        assertThat(v.hasInput()).isFalse();
        v.width = 1920;
        v.height = 0;
        assertThat(v.hasInput()).isFalse();

        assertThat(SignalValues.changed(null, null)).isFalse();
        assertThat(SignalValues.changed(null, new SignalValues())).isTrue();
        SignalValues a = new SignalValues(), b = new SignalValues();
        assertWithMessage("both without HDR").that(SignalValues.changed(a, b)).isFalse();
        b.hdrType = 1;
        assertThat(SignalValues.changed(a, b)).isTrue();
        a.hdrType = 1;
        b.hdrType = 1;
        assertWithMessage("the same HDR kind").that(SignalValues.changed(a, b)).isFalse();
        b.hdrType = 2;
        assertThat(SignalValues.changed(a, b)).isTrue();
    }

    @Test
    void valuesChipRateKeptWhileTheChipHasAPicture() {
        SignalValues v = new SignalValues(), fresh = new SignalValues();
        fresh.chipWidth = 3840;
        fresh.chipRateCenti = 6000;
        v.merge(fresh, EnumSet.of(SignalItem.CHIP), 0);
        fresh.chipRateCenti = 0;
        v.merge(fresh, EnumSet.of(SignalItem.CHIP), 1);
        assertWithMessage("a picture without its rate keeps the last rate").that(v.chipRateCenti).isEqualTo(6000);
        fresh.chipWidth = 0;
        v.merge(fresh, EnumSet.of(SignalItem.CHIP), 2);
        assertWithMessage("no picture: no rate").that(v.chipRateCenti).isEqualTo(0);
    }

    @Test
    void steadyRateEdges() {
        assertWithMessage("0.5 % off a table rate still counts as it").that(SteadyRate.nominal(2412)).isEqualTo(2400);
        assertWithMessage("halfway between two table rates: the lower").that(SteadyRate.nominal(5997)).isEqualTo(5994);
        SteadyRate r = new SteadyRate();
        r.next(1920, 1080, 4000, false);
        r.next(1920, 1080, 3980, false);
        assertWithMessage("40 Hz and 39.8 Hz (0.5 % apart) agree").that(r.next(1920, 1080, 3980, false)).isEqualTo(4000);
    }

    @Test
    void steadyRateNoSignalResets() {
        for (int[] gone : new int[][] {{1920, 1080, 0}, {0, 1080, 6000}, {1920, 0, 6000}}) {
            SteadyRate r = new SteadyRate();
            assertThat(r.next(1920, 1080, 6000, false)).isEqualTo(6000);
            assertWithMessage("no signal %s", List.of(gone[0], gone[1], gone[2]))
                    .that(r.next(gone[0], gone[1], gone[2], false)).isEqualTo(0);
            assertWithMessage("after it two agreeing reads again").that(r.next(1920, 1080, 6000, false)).isEqualTo(0);
            assertThat(r.next(1920, 1080, 6000, false)).isEqualTo(6000);
        }
    }

    @Test
    void okHoldBusyWhileAPressIsFollowed() {
        OkHold h = new OkHold();
        assertThat(h.busy()).isFalse();
        h.key(true, true, 0, OkHold.Shown.CARD, 0);
        assertThat(h.busy()).isTrue();
    }

    @Test
    void formatWatchCalls() {
        FormatWatch w = new FormatWatch();
        assertThat(w.refresh()).isEqualTo(SignalRefresh.NORMAL);
        w.refresh(SignalRefresh.FAST);
        assertThat(w.refresh()).isEqualTo(SignalRefresh.FAST);
        w.refresh(null);
        assertThat(w.refresh()).isEqualTo(SignalRefresh.NORMAL);

        w.signal(null, 0);
        assertWithMessage("no signal: nothing to ask").that(w.due(true, 0)).isEqualTo(0);
        w.signal("1:3840x2160p@6000/0", 0);
        long id = w.due(true, 0);
        assertWithMessage("ids are positive").that(id).isGreaterThan(0L);
        assertWithMessage("an empty answer to an empty card: no change")
                .that(w.answer(id, null, 1, 3840, 2160)).isFalse();
        w.signal(null, 10);
        assertWithMessage("the signal gone").that(w.due(true, 20_000)).isEqualTo(0);
    }

    @Test
    void formatWatchAsksAgainAfterItsPeriodAndReportsChangesOnly() {
        HdmiRxInfo info = HdmiRxInfo.parse("Mstar HDMI IP0 Info\nHDE: 3840\nVDE: 2160\nColor depth 10 bit\n");
        FormatWatch w = new FormatWatch();
        w.signal("0:3840x2160p@6000/0", 0);
        long id = w.due(true, 100);
        assertWithMessage("the first answer shows").that(w.answer(id, info, 0, 3840, 2160)).isTrue();
        long period = SignalRefresh.NORMAL.periodMs;
        assertThat(w.due(true, 100 + period - 1)).isEqualTo(0);
        id = w.due(true, 100 + period);
        assertThat(id).isGreaterThan(0L);
        assertWithMessage("the same answer again").that(w.answer(id, info, 0, 3840, 2160)).isFalse();
        id = w.due(true, 100 + 2 * period);
        assertWithMessage("no answer now").that(w.answer(id, null, 0, 3840, 2160)).isTrue();
        assertThat(w.shown()).isNull();
    }

    @Test
    void wordsWithoutMenuNames() {
        SignalText.Words w = new SignalText.Words() {
            @Override
            public String get(String key, Object... args) { return key; }

            @Override
            public char decimal() { return '.'; }
        };
        assertThat(w.menuTitle("picture.mode")).isNull();
        assertThat(w.menuOption("picture.mode", "standard")).isNull();
    }

    @Test
    void rxBlockWithoutAFullSizeIsNoSignal() {
        String live = "Mstar HDMI IP0 Info\nHDE: 3840\nVDE: 2160\nColor depth 10 bit\n";
        for (String other : new String[] {"HDE: 1920", "VDE: 1080", "Signal invalid\nHDE: 1920\nVDE: 1080"}) {
            HdmiRxInfo i = HdmiRxInfo.parse(live + "Mstar HDMI IP1 Info\n" + other + "\n");
            assertWithMessage("IP1 with %s", other.replace('\n', ' ')).that(i).isNotNull();
            assertThat(i.port).isEqualTo(0);
        }
        HdmiRxInfo i = HdmiRxInfo.parse(live + "AVI packet Byte " + HdmiRxInfo.AVI_BYTES + ": 0x40\n");
        assertWithMessage("a packet byte past the packet is dropped").that(i).isNotNull();
    }
    @Test
    void formatTables() {
        String[] aspect = {SignalFormat.ASPECT_4_3, SignalFormat.ASPECT_16_9, SignalFormat.ASPECT_AUTO, null,
                SignalFormat.ASPECT_ORIGINAL, SignalFormat.ASPECT_21_9, SignalFormat.ASPECT_32_9, null};
        for (int v = 0; v < aspect.length; v++) assertWithMessage("aspect %s", v)
                .that(SignalFormat.aspectSettingToken(v)).isEqualTo(aspect[v]);
        assertThat(SignalFormat.dvKey(null)).isNull();
        assertThat(SignalFormat.dvKey(SignalFormat.DV_BRIGHT)).isEqualTo(SignalText.DV_BRIGHT);
        assertThat(SignalFormat.dvKey(SignalFormat.DV_DARK)).isEqualTo(SignalText.DV_DARK);
        assertThat(SignalFormat.dvKey(7)).isNull();
        String[] range = {SignalText.RANGE_AUTO, SignalText.RANGE_FULL, SignalText.RANGE_LIMITED};
        for (int v = 0; v < range.length; v++) assertThat(SignalFormat.rangeKey(SignalFormat.rangeToken(v)))
                .isEqualTo(range[v]);
        assertThat(SignalFormat.rangeToken(3)).isNull();
        assertThat(SignalFormat.rangeKey("x")).isNull();
        String[] sound = {SignalText.FMT_AUTO, SignalText.FMT_PCM, SignalText.FMT_PASS, SignalText.FMT_MANUAL};
        for (int v = 0; v < sound.length; v++) assertThat(SignalFormat.soundFormatKey(SignalFormat.soundFormatToken(v)))
                .isEqualTo(sound[v]);
        assertThat(SignalFormat.soundFormatToken(4)).isNull();
        assertThat(SignalFormat.soundFormatKey("x")).isNull();
        String[][] out = {{SignalFormat.OUT_SPEAKER, SignalText.OUT_SPEAKER}, {SignalFormat.OUT_ARC, SignalText.OUT_ARC},
                {SignalFormat.OUT_EARC, SignalText.OUT_EARC}, {SignalFormat.OUT_BT, SignalText.OUT_BT},
                {SignalFormat.OUT_USB, SignalText.OUT_USB}, {SignalFormat.OUT_WIRED, SignalText.OUT_WIRED},
                {SignalFormat.OUT_HDMI, SignalText.OUT_HDMI}, {"x", SignalText.OUT_OTHER}, {null, null}};
        for (String[] o : out) assertWithMessage("out %s", o[0]).that(SignalFormat.outKey(o[0])).isEqualTo(o[1]);
        String[][] color = {{HdmiRxInfo.RGB, "RGB 4:4:4"}, {HdmiRxInfo.YUV444, "YUV 4:4:4"},
                {HdmiRxInfo.YUV422, "YUV 4:2:2"}, {HdmiRxInfo.YUV420, "YUV 4:2:0"}, {"x", null}, {null, null}};
        for (String[] c : color) assertThat(SignalFormat.colorFormat(c[0])).isEqualTo(c[1]);
        String[][] space = {{HdmiRxInfo.BT601, "BT.601"}, {HdmiRxInfo.BT709, "BT.709"}, {HdmiRxInfo.BT2020, "BT.2020"},
                {HdmiRxInfo.BT2020_CL, "BT.2020 CL"}, {HdmiRxInfo.XVYCC601, "xvYCC 601"},
                {HdmiRxInfo.XVYCC709, "xvYCC 709"}, {HdmiRxInfo.SYCC601, "sYCC 601"},
                {HdmiRxInfo.OPYCC601, "opYCC 601"}, {HdmiRxInfo.OPRGB, "opRGB"}, {HdmiRxInfo.P3, "DCI-P3"},
                {"x", null}, {null, null}};
        for (String[] c : space) assertThat(SignalFormat.colorimetry(c[0])).isEqualTo(c[1]);
        assertThat(SignalFormat.device("Sony", null)).isEqualTo("Sony");
        assertThat(SignalFormat.device(null, "PS5")).isEqualTo("PS5");
        assertThat(SignalFormat.device("Sony", "PS5")).isEqualTo("Sony PS5");
    }

    @Test
    void formatSameSpaceAndLimits() {
        assertThat(SignalFormat.sameSpace(HdmiRxInfo.P3, "p3")).isTrue();
        assertThat(SignalFormat.sameSpace(HdmiRxInfo.BT709, "p3")).isFalse();
        assertThat(SignalFormat.sameSpace(HdmiRxInfo.OPRGB, "adobe")).isTrue();
        assertThat(SignalFormat.sameSpace(HdmiRxInfo.P3, "adobe")).isFalse();
        assertThat(SignalFormat.sameSpace(HdmiRxInfo.BT709, "bt709")).isTrue();
        assertThat(SignalFormat.sameSpace(HdmiRxInfo.P3, "bt709")).isFalse();
        assertWithMessage("the smallest").that(SignalFormat.plausible(640, 480, 2300)).isTrue();
        assertWithMessage("the largest").that(SignalFormat.plausible(7680, 4320, 24500)).isTrue();
        int[][] beyond = {{639, 480, 2300}, {7681, 480, 2300}, {640, 479, 2300}, {640, 4321, 2300}, {640, 480, 2299},
                {640, 480, 24501}};
        for (int[] b : beyond) assertWithMessage("%s x %s @ %s", b[0], b[1], b[2])
                .that(SignalFormat.plausible(b[0], b[1], b[2])).isFalse();
        assertThat(SignalFormat.temp(SignalFormat.TEMP_MIN)).isEqualTo(SignalFormat.TEMP_MIN);
        assertThat(SignalFormat.temp(SignalFormat.TEMP_MAX)).isEqualTo(SignalFormat.TEMP_MAX);
        assertThat(SignalFormat.temp(SignalFormat.TEMP_MAX + 1)).isNull();
        assertThat(SignalFormat.physical(0x1234)).isEqualTo("1.2.3.4");
        assertThat(SignalFormat.physical(0xFFFF)).isEqualTo("15.15.15.15");
        assertThat(SignalFormat.physical(0x10000)).isNull();
        assertWithMessage("16:9 from").that(SignalFormat.aspectOf(1765, 1000)).isEqualTo(SignalFormat.ASPECT_16_9);
        assertWithMessage("16:9 to").that(SignalFormat.aspectOf(1790, 1000)).isEqualTo(SignalFormat.ASPECT_16_9);
        assertThat(SignalFormat.aspectOf(1764, 1000)).isNull();
        assertThat(SignalFormat.aspectOf(1791, 1000)).isNull();
    }

    @Test
    void rxInfoCompare() {
        HdmiRxInfo i = new HdmiRxInfo();
        assertWithMessage("no port").that(i.usable()).isFalse();
        i.port = 0;
        assertWithMessage("nothing read").that(i.usable()).isFalse();
        i.quant = HdmiRxInfo.FULL;
        assertThat(i.usable()).isTrue();
        assertWithMessage("no size").that(i.sameSize(0, 0)).isFalse();
        i.width = 1920;
        i.height = 1080;
        assertThat(i.sameSize(1920, 1080)).isTrue();
        assertThat(i.sameSize(0, 1080)).isFalse();
        assertThat(i.sameSize(1920, 0)).isFalse();
        String plain = i.toString();
        assertThat(plain).isEqualTo("port=0 1920x1080 null 0bit null full vic=-1 aspect=null");
        i.colorimetryDefault = true;
        i.eotf = 2;
        i.sourceVendor = "Sony";
        i.link = HdmiRxInfo.LINK_FRL;
        i.frlGbps = 10;
        i.frlLanes = 4;
        assertThat(i.toString()).isEqualTo("port=0 1920x1080 null 0bit null(default) full vic=-1 aspect=null eotf=2"
                + " master=0/0 null cll=0 fall=0 spd=Sony/null/0 link=frl10x4");
        i.link = HdmiRxInfo.LINK_TMDS;
        assertThat(i.toString()).endsWith(" link=tmds");
        i.eotf = 0;
        assertWithMessage("EOTF 0 (SDR) is told too").that(i.toString()).contains(" eotf=0 ");
    }

    @Test
    void rxDumpsAndPorts() {
        String old = "Mstar HDMI IP1 Info\nHDE: 1920\nVDE: 1080\n";
        HdmiRxInfo i = HdmiRxInfo.parse(old + "Mstar HDMI port0 Info\nMstar HDMI IP0 Info\nHDE: 3840\nVDE: 2160\n");
        assertWithMessage("a new dump drops the blocks of the one before").that(i).isNotNull();
        assertThat(i.width).isEqualTo(3840);
        assertWithMessage("IP1 showing input 0").that(rx("ucHDMIInfoSource 0").port).isEqualTo(0);
        assertThat(HdmiRxInfo.parse(old + "ucHDMIInfoSource 0\n").port).isEqualTo(0);
        assertThat(rx("Color space YUV").format).isNull();
        assertThat(rx("Color space YUV444").format).isEqualTo(HdmiRxInfo.YUV444);
    }

    @Test
    void rxColorimetryAndQuantEdges() {
        String[] sd = avi(2 << 5, 0, 0, 0, 0);
        assertWithMessage("YUV at 576 lines: BT.601").that(HdmiRxInfo.parse("Mstar HDMI IP0 Info\nHDE: 720\nVDE: 576\n"
                + String.join("\n", sd)).colorimetry).isEqualTo(HdmiRxInfo.BT601);
        assertWithMessage("YUV at 1080 lines: BT.709").that(rx(sd).colorimetry).isEqualTo(HdmiRxInfo.BT709);
        int[] ace = {0x00, 0x10, 0x20};
        String[] want = {HdmiRxInfo.P3, HdmiRxInfo.P3, null};
        for (int k = 0; k < ace.length; k++) {
            int[] b = new int[14];
            b[1] = 0xC0;
            b[2] = 0x70;
            b[13] = ace[k];
            assertWithMessage("extended colorimetry 7, ACE %s", ace[k] >> 4).that(rx(avi(b)).colorimetry)
                    .isEqualTo(want[k]);
        }
        assertWithMessage("RGB at VIC 1 (VGA): full").that(rx(avi(0, 0, 0, 1, 0)).quant).isEqualTo(HdmiRxInfo.FULL);
        assertWithMessage("RGB at VIC 2: limited").that(rx(avi(0, 0, 0, 2, 0)).quant).isEqualTo(HdmiRxInfo.LIMITED);
    }

    private static HdmiRxInfo rx(String... lines) {
        return HdmiRxInfo.parse("Mstar HDMI IP0 Info\nHDE: 1920\nVDE: 1080\n" + String.join("\n", lines) + "\n");
    }

    private static String[] avi(int... b) {
        String[] out = new String[b.length];
        for (int k = 0; k < b.length; k++) out[k] = String.format("AVI packet Byte %d: 0x%02x", k, b[k]);
        return out;
    }

    @Test
    void rxFormatDepthAndQuantFromPackets() {
        String[] y = {HdmiRxInfo.RGB, HdmiRxInfo.YUV422, HdmiRxInfo.YUV444, HdmiRxInfo.YUV420, null};
        for (int v = 0; v < y.length; v++) assertWithMessage("Y %s", v).that(rx(avi(v << 5, 0, 0, 0, 0)).format)
                .isEqualTo(y[v]);
        int[] gc = {0, 0, 0, 0, 8, 10, 12, 16};
        for (int cd = 3; cd < gc.length; cd++) assertWithMessage("GC CD %s", cd)
                .that(rx("GC packet Byte 1: 0x0" + cd).depth).isEqualTo(gc[cd]);
        assertWithMessage("no such depth").that(rx("Color depth 9 bit").depth).isEqualTo(0);
        assertWithMessage("16 bit").that(rx("Color depth 16 bit").depth).isEqualTo(16);
        String[] rgb = avi(0, 0, 0, 0, 0);
        assertWithMessage("RGB, VIC 0, no HDMI VIC: full").that(rx(rgb).quant).isEqualTo(HdmiRxInfo.FULL);
        String[] vs = {"VS packet Byte 0: 0x81", "VS packet Byte 5: 0x03", "VS packet Byte 6: 0x0c",
                "VS packet Byte 7: 0x00", "VS packet Byte 8: 0x20"};
        List<String> both = new java.util.ArrayList<>(List.of(rgb));
        both.addAll(List.of(vs));
        assertWithMessage("an HDMI VIC (4K): limited").that(rx(both.toArray(new String[0])).quant)
                .isEqualTo(HdmiRxInfo.LIMITED);
        both.set(both.size() - 1, "VS packet Byte 8: 0x40");
        assertWithMessage("3D, no HDMI VIC: full").that(rx(both.toArray(new String[0])).quant)
                .isEqualTo(HdmiRxInfo.FULL);
        assertWithMessage("RGB, Q reserved").that(rx(avi(0, 0, 3 << 2, 0, 0)).quant).isNull();
    }
    private static SignalSheet.Row row(SignalValues v, String key) {
        for (SignalSheet.Row r : SignalSheet.build(v, SignalTest.allItems(), SignalTest.WORDS).rows) {
            if (key.equals(r.key)) return r;
        }
        return null;
    }

    private static SignalValues withRx(HdmiRxInfo rx) {
        SignalValues v = SignalTest.full();
        rx.port = v.port;
        rx.width = v.width;
        rx.height = v.height;
        rx.quant = HdmiRxInfo.FULL;
        v.rx = rx;
        return v;
    }

    @Test
    void sheetDeviceKinds() {
        int[] kind = {1, 2, 8, 9, 10, 13, 3};
        String[] key = {SignalText.KIND_STB, SignalText.KIND_DVD, SignalText.KIND_GAME, SignalText.KIND_PC,
                SignalText.KIND_BLURAY, SignalText.KIND_PLAYER, null};
        for (int k = 0; k < kind.length; k++) {
            HdmiRxInfo rx = new HdmiRxInfo();
            rx.sourceVendor = "Sony";
            rx.sourceKind = kind[k];
            assertWithMessage("kind %s", kind[k]).that(row(withRx(rx), SignalText.R_DEVICE).small).isEqualTo(key[k]);
        }
    }

    @Test
    void sheetLinkAndLight() {
        String[][] link = {{HdmiRxInfo.LINK_TMDS20, SignalText.LINK_TMDS20}, {HdmiRxInfo.LINK_TMDS, SignalText.LINK_TMDS},
                {HdmiRxInfo.LINK_FRL, SignalText.LINK_FRL + "|40|4"}, {null, null}};
        for (String[] l : link) {
            HdmiRxInfo rx = new HdmiRxInfo();
            rx.link = l[0];
            rx.frlGbps = 40;
            rx.frlLanes = 4;
            assertWithMessage("link %s", l[0]).that(row(withRx(rx), SignalText.R_LINK).small).isEqualTo(l[1]);
        }
        int[][] light = {{1000, 400}, {1000, 0}, {0, 400}, {0, 0}};
        String[] text = {SignalText.LIGHT_BOTH + "|1000|400", SignalText.LIGHT_CLL + "|1000",
                SignalText.LIGHT_FALL + "|400", null};
        for (int k = 0; k < light.length; k++) {
            HdmiRxInfo rx = new HdmiRxInfo();
            rx.eotf = InfoFrames.EOTF_PQ;
            rx.maxCll = light[k][0];
            rx.maxFall = light[k][1];
            SignalSheet.Row r = row(withRx(rx), SignalText.R_LIGHT);
            assertWithMessage("light %s", k).that(r == null ? null : r.value).isEqualTo(text[k]);
        }
        HdmiRxInfo rx = new HdmiRxInfo();
        rx.eotf = InfoFrames.EOTF_PQ;
        rx.masterMax = 1;
        rx.masterMin = 1;
        SignalSheet.Row m = row(withRx(rx), SignalText.R_MASTERING);
        assertWithMessage("the smallest mastering light").that(m).isNotNull();
        assertThat(m.small).isNotNull();
        rx.masterMin = 0;
        assertWithMessage("no minimum").that(row(withRx(rx), SignalText.R_MASTERING).small).isNull();
        rx.masterMax = 0;
        assertWithMessage("no maximum").that(row(withRx(rx), SignalText.R_MASTERING)).isNull();
        rx.depth = 0;
        assertWithMessage("no depth").that(row(withRx(rx), SignalText.R_DEPTH)).isNull();
    }

    @Test
    void sheetPortAspectAndFlags() {
        Boolean[][] port = {{false, false}, {true, true}, {true, false}, {false, true}};
        String[] text = {SignalText.PORT_PLAIN, SignalText.PORT_CEC + ", " + SignalText.PORT_ARC, SignalText.PORT_CEC,
                SignalText.PORT_ARC};
        for (int k = 0; k < port.length; k++) {
            SignalValues v = SignalTest.full();
            v.cec = port[k][0];
            v.arc = port[k][1];
            assertWithMessage("cec %s arc %s", port[k][0], port[k][1]).that(row(v, SignalText.R_PORT).value)
                    .isEqualTo(text[k]);
        }
        SignalValues v = SignalTest.full();
        v.cec = null;
        assertThat(row(v, SignalText.R_PORT)).isNull();
        String[][] aspect = {{SignalFormat.ASPECT_AUTO, SignalText.ASPECT_AUTO},
                {SignalFormat.ASPECT_ORIGINAL, SignalText.ASPECT_ORIGINAL}, {SignalFormat.ASPECT_21_9, "21:9"}};
        for (String[] a : aspect) {
            v = SignalTest.full();
            v.width = 720;
            v.height = 576;
            v.aspectSetting = a[0];
            assertWithMessage("setting %s", a[0]).that(row(v, SignalText.R_ASPECT).value).isEqualTo(a[1]);
        }
        v = SignalTest.full();
        v.imax = true;
        v.vrr = true;
        v.game = true;
        assertThat(row(v, SignalText.R_IMAX).value).isEqualTo(SignalText.YES);
        assertThat(row(v, SignalText.R_IMAX).tone).isEqualTo(RowTone.OK);
        assertThat(row(v, SignalText.R_FILMMAKER).value).isEqualTo(SignalText.NO);
        assertThat(row(v, SignalText.R_FILMMAKER).tone).isEqualTo(RowTone.PLAIN);
        assertThat(row(v, SignalText.R_VRR).value).isEqualTo(SignalText.ON);
        assertThat(row(v, SignalText.R_VRR).tone).isEqualTo(RowTone.OK);
        assertThat(row(v, SignalText.R_FREESYNC).value).isEqualTo(SignalText.OFF);
        assertThat(row(v, SignalText.R_FREESYNC).tone).isEqualTo(RowTone.PLAIN);
        assertThat(row(v, SignalText.R_GAME_MODE).value).isEqualTo(SignalText.ON);
        assertThat(row(v, SignalText.R_GAME_MODE).tone).isEqualTo(RowTone.OK);
    }

    @Test
    void sheetScreenAndChipEdges() {
        SignalValues v = SignalTest.full();
        v.port = 0;
        v.screenRateCenti = 0;
        assertWithMessage("the screen without a rate: the size alone on its own row, no big line").that(
                SignalSheet.build(v, SignalTest.allItems(), SignalTest.WORDS).cardRows.toString())
                .contains("r_screen = 1920\u00d71080,");
        v.screenWidth = 0;
        assertWithMessage("no screen size: no screen row").that(SignalSheet.build(v, SignalTest.allItems(),
                SignalTest.WORDS).cardRows.toString()).doesNotContain("r_screen");
        v = SignalTest.full();
        v.chipHeight = 0;
        assertWithMessage("a chip rate without its size").that(row(v, SignalText.R_CHIP).value)
                .isEqualTo(SignalText.HZ + "|24");
        v.chipHeight = 2160;
        v.chipWidth = 0;
        assertThat(row(v, SignalText.R_CHIP).value).isEqualTo(SignalText.HZ + "|24");
    }
    /** A printed packet in the HEADER_PAD layout (type, version, length, pad, PB0 = checksum, PB1..). */
    private static int[] packet(int type, int length, int[] pb) {
        int[] b = new int[4 + length + 1];
        b[0] = type;
        b[1] = 1;
        b[2] = length;
        int sum = type + 1 + length;
        for (int k = 1; k <= length; k++) {
            b[4 + k] = pb[k];
            sum += pb[k];
        }
        b[4] = (256 - (sum & 0xFF)) & 0xFF;
        return b;
    }

    private static void u16(int[] pb, int k, int v) {
        pb[k] = v & 0xFF;
        pb[k + 1] = v >> 8;
    }

    /** Static HDR metadata: EOTF, primaries {x, y} x3, white point, max / min mastering light, MaxCLL, MaxFALL. */
    private static int[] drm(int eotf, int[][] prim, int wx, int wy, int max, int min, int cll, int fall) {
        int[] pb = new int[InfoFrames.DRM_LENGTH + 1];
        pb[1] = eotf;
        for (int i = 0; i < 3; i++) {
            u16(pb, 3 + 4 * i, prim[i][0]);
            u16(pb, 5 + 4 * i, prim[i][1]);
        }
        u16(pb, 15, wx);
        u16(pb, 17, wy);
        u16(pb, 19, max);
        u16(pb, 21, min);
        u16(pb, 23, cll);
        u16(pb, 25, fall);
        return pb;
    }

    private static final int[][] BT2020 = {{8500, 39850}, {6550, 2300}, {35400, 14600}};

    private static HdmiRxInfo hdr(int[] pb) {
        HdmiRxInfo i = new HdmiRxInfo();
        InfoFrames.hdr(packet(InfoFrames.DRM_TYPE, InfoFrames.DRM_LENGTH, pb), i);
        return i;
    }

    @Test
    void hdrPacket() {
        HdmiRxInfo i = hdr(drm(2, BT2020, 15635, 16450, 1000, 50, 1000, 400));
        assertThat(i.eotf).isEqualTo(2);
        assertThat(i.masterPrimaries).isEqualTo(HdmiRxInfo.BT2020);
        assertThat(List.of(i.masterMax, i.masterMin, i.maxCll, i.maxFall)).containsExactly(1000, 50, 1000, 400)
                .inOrder();
        int[][] p3 = {{13250, 34500}, {7500, 3000}, {34000, 16000}}, bt709 = {{15000, 30000}, {7500, 3000},
                {32000, 16500}}, other = {{10000, 30000}, {7500, 3000}, {32000, 16500}};
        assertThat(hdr(drm(2, p3, 15635, 16450, 1000, 50, 0, 0)).masterPrimaries).isEqualTo(HdmiRxInfo.P3);
        assertThat(hdr(drm(2, bt709, 15635, 16450, 1000, 50, 0, 0)).masterPrimaries).isEqualTo(HdmiRxInfo.BT709);
        assertThat(hdr(drm(2, other, 15635, 16450, 1000, 50, 0, 0)).masterPrimaries).isNull();
        int[][] near = {{8750, 39850}, {6550, 2050}, {35400, 14600}}, far = {{8751, 39850}, {6550, 2300}, {35400, 14600}},
                farY = {{8500, 39850}, {6550, 2049}, {35400, 14600}};
        assertWithMessage("250 off: still BT.2020").that(hdr(drm(2, near, 15635, 16450, 1, 1, 0, 0)).masterPrimaries)
                .isEqualTo(HdmiRxInfo.BT2020);
        assertThat(hdr(drm(2, far, 15635, 16450, 1, 1, 0, 0)).masterPrimaries).isNull();
        assertThat(hdr(drm(2, farY, 15635, 16450, 1, 1, 0, 0)).masterPrimaries).isNull();
    }

    @Test
    void hdrPacketLimits() {
        assertWithMessage("all zero: not told").that(hdr(new int[InfoFrames.DRM_LENGTH + 1]).eotf).isEqualTo(0);
        int[] pq = new int[InfoFrames.DRM_LENGTH + 1];
        pq[1] = 2;
        assertWithMessage("PQ, metadata not told").that(hdr(pq).eotf).isEqualTo(2);
        assertWithMessage("EOTF 3 (HLG)").that(hdr(drm(3, BT2020, 15635, 16450, 1000, 50, 0, 0)).eotf).isEqualTo(3);
        int[][] bad = {{4, 15635, 16450, 0}, {8 + 2, 15635, 16450, 0}, {2, 15635, 16450, 1},
                {2, 12500 - 1, 16450, 0}, {2, 21000 + 1, 16450, 0},
                {2, 15635, 12500 - 1, 0}, {2, 15635, 21000 + 1, 0}};
        for (int[] b : bad) {
            int[] pb = drm(b[0], BT2020, b[1], b[2], 1000, 50, 0, 0);
            pb[2] = b[3];
            assertWithMessage("eotf %s white %s,%s id %s", b[0], b[1], b[2], b[3]).that(hdr(pb).eotf).isEqualTo(-1);
        }
        int[][] edge = {{12500, 12500}, {21000, 21000}};
        for (int[] e : edge) assertWithMessage("white %s", e[0]).that(hdr(drm(2, BT2020, e[0], e[1], 1, 1, 0, 0)).eotf)
                .isEqualTo(2);
        int[][] wide = {{50000, 39850}, {6550, 2300}, {35400, 14600}}, past = {{50001, 39850}, {6550, 2300}, {35400, 14600}};
        assertWithMessage("x = 0.5").that(hdr(drm(2, wide, 15635, 16450, 1, 1, 0, 0)).eotf).isEqualTo(2);
        assertWithMessage("x past 0.5").that(hdr(drm(2, past, 15635, 16450, 1, 1, 0, 0)).eotf).isEqualTo(-1);
        int[] pb = drm(2, BT2020, 15635, 16450, 1000, 50, 0, 0);
        int sum = InfoFrames.DRM_TYPE + 1 + InfoFrames.DRM_LENGTH;
        for (int k = 1; k < pb.length; k++) sum += pb[k];
        pb[25] = (256 - (sum & 0xFF)) & 0xFF;
        assertWithMessage("checksum byte 0").that(packet(InfoFrames.DRM_TYPE, InfoFrames.DRM_LENGTH, pb)[4]).isEqualTo(0);
        assertThat(hdr(pb).maxFall).isEqualTo(pb[25]);
    }

    private static HdmiRxInfo spd(String vendor, String product, int kind) {
        int[] pb = new int[InfoFrames.SPD_LENGTH + 1];
        for (int k = 0; k < vendor.length(); k++) pb[1 + k] = vendor.charAt(k);
        for (int k = 0; k < product.length(); k++) pb[9 + k] = product.charAt(k);
        pb[25] = kind;
        HdmiRxInfo i = new HdmiRxInfo();
        InfoFrames.spd(packet(InfoFrames.SPD_TYPE, InfoFrames.SPD_LENGTH, pb), i);
        return i;
    }

    @Test
    void spdPacket() {
        HdmiRxInfo i = spd("Sony", "PS5", 8);
        assertThat(List.of(i.sourceVendor, i.sourceProduct)).containsExactly("Sony", "PS5").inOrder();
        assertThat(i.sourceKind).isEqualTo(8);
        assertWithMessage("8 letters").that(spd("ABCDEFGH", "P", 1).sourceVendor).isEqualTo("ABCDEFGH");
        assertWithMessage("kind 0").that(spd("Sony", "PS5", 0).sourceVendor).isEqualTo("Sony");
        assertWithMessage("kind 0x0D").that(spd("Sony", "PS5", 0x0D).sourceVendor).isEqualTo("Sony");
        assertWithMessage("kind 0x0E").that(spd("Sony", "PS5", 0x0E).sourceVendor).isNull();
        assertWithMessage("~").that(spd("Sony~", "PS5", 1).sourceVendor).isEqualTo("Sony~");
        assertWithMessage("DEL").that(spd("Sony\u007f", "PS5", 1).sourceVendor).isNull();
        assertWithMessage("a control code").that(spd("Sony\u001f", "PS5", 1).sourceVendor).isNull();
        assertWithMessage("blanks only").that(spd("    ", "PS5", 1).sourceVendor).isNull();
        assertWithMessage("a name in the product only").that(spd("", "PS5", 1).sourceVendor).isNull();
    }

    // ---- the second PIT round: the receiver dump's ports, the InfoFrame byte checks, the edges of the rate rules
    // (the mutants no test can kill are listed with their reason in test/pit-equivalents.tsv)

    private static HdmiRxInfo dump(String... lines) {
        return HdmiRxInfo.parse(String.join("\n", lines) + "\n");
    }

    private static final String IP0 = "Mstar HDMI IP0 Info\nHDE: 1920\nVDE: 1080",
            IP1 = "Mstar HDMI IP1 Info\nHDE: 3840\nVDE: 2160";

    @Test
    void rxPortSectionSize() {
        HdmiRxInfo i = dump("Mstar HDMI port0 Info", "HDE: 1280  VDE: 720", IP0);
        assertWithMessage("the size of port 0's section wins over the block's").that(List.of(i.width, i.height))
                .containsExactly(1280, 720).inOrder();
        for (String none : new String[] {"HDE: 1  VDE: 1", "HDE: 1  VDE: 720", "HDE: 1280  VDE: 1"}) {
            i = dump("Mstar HDMI port0 Info", none, IP0);
            assertWithMessage("%s: no picture, the block's own size", none).that(List.of(i.width, i.height))
                    .containsExactly(1920, 1080).inOrder();
        }
        i = dump("Mstar HDMI port0 Info", "HDE: 1280  VDE: 720", IP0, "Mstar HDMI port0 Info", "Mstar HDMI IP0 Info",
                "HDE: 3840", "VDE: 2160");
        assertWithMessage("a new dump drops the port sizes of the one before").that(i.width).isEqualTo(3840);
        String sections = "Mstar HDMI port0 Info\nHDE: 1280  VDE: 720\nMstar HDMI port1 Info\nHDE: 3840  VDE: 2160";
        i = dump(sections, "Mstar HDMI IP1 Info", "ucHDMIInfoSource 0", "HDE: 1920", "VDE: 1080");
        assertWithMessage("IP1 showing input 0: port 0 and the size of its section").that(List.of(i.port, i.width))
                .containsExactly(0, 1280).inOrder();
        i = dump(sections, "Mstar HDMI IP1 Info", "HDE: 1920", "VDE: 1080");
        assertWithMessage("IP1 without a source line: port 1 and its section").that(List.of(i.port, i.width))
                .containsExactly(1, 3840).inOrder();
    }

    @Test
    void rxActivePort() {
        HdmiRxInfo i = dump("Active HDMI Port 0", "Mstar HDMI IP0 Info", "ucHDMIInfoSource 0", "HDE: 1920", "VDE: 1080",
                "Mstar HDMI IP1 Info", "ucHDMIInfoSource 1", "HDE: 3840", "VDE: 2160");
        assertWithMessage("port 0 active: the block showing input 0").that(List.of(i.port, i.width))
                .containsExactly(0, 1920).inOrder();
        i = dump("Active HDMI Port 1", IP0, IP1);
        assertWithMessage("no source lines: the block with the active port's number").that(List.of(i.port, i.width))
                .containsExactly(1, 3840).inOrder();
        assertWithMessage("IP1 showing input 0 while port 1 is active: not the active port's data")
                .that(dump("Active HDMI Port 1", "Mstar HDMI IP1 Info", "ucHDMIInfoSource 0", "HDE: 1920", "VDE: 1080"))
                .isNull();
        assertWithMessage("port 0 active, the only live block is port 1's").that(dump("Active HDMI Port 0", IP1)).isNull();
    }

    @Test
    void rxFormatFlagAndExtendedColorimetry() {
        assertWithMessage("the 4:2:0 flag alone").that(rx("bYUV420Flag 1").format).isEqualTo(HdmiRxInfo.YUV420);
        assertWithMessage("the flag off").that(rx("bYUV420Flag 0").format).isNull();
        assertWithMessage("the colour space line wins over the flag").that(rx("Color space RGB444", "bYUV420Flag 1").format)
                .isEqualTo(HdmiRxInfo.RGB);
        assertWithMessage("extended colorimetry 0: xvYCC 601").that(rx(avi(2 << 5, 0xC0, 0x00, 0, 0)).colorimetry)
                .isEqualTo(HdmiRxInfo.XVYCC601);
    }

    @Test
    void rxHdmiVicNeedsTheWholeOui() {
        List<String> l = new ArrayList<>(List.of(avi(0, 0, 0, 0, 0)));
        l.addAll(List.of("VS packet Byte 0: 0x81", "VS packet Byte 5: 0x03", "VS packet Byte 6: 0x0c",
                "VS packet Byte 7: 0x5a", "VS packet Byte 8: 0x20"));
        assertWithMessage("OUI 5A0C03 is not HDMI 1.4's 000C03: no HDMI VIC, RGB stays full")
                .that(rx(l.toArray(new String[0])).quant).isEqualTo(HdmiRxInfo.FULL);
    }

    private static HdmiRxInfo hdrPrinted(int[] printed) {
        HdmiRxInfo i = new HdmiRxInfo();
        InfoFrames.hdr(printed, i);
        return i;
    }

    @Test
    void hdrWithoutHeader() {
        // PB1..PB26 printed alone (the FROM_PB1 layout: no header, no checksum)
        int[] pb = drm(2, BT2020, 15635, 16450, 1000, 50, 0xFF, 400);
        assertWithMessage("a byte of 0xFF is a byte").that(hdrPrinted(Arrays.copyOfRange(pb, 1, pb.length)).maxCll)
                .isEqualTo(0xFF);
        pb[23] = 0x100;
        assertWithMessage("a value above 0xFF is no packet byte").that(hdrPrinted(Arrays.copyOfRange(pb, 1, pb.length)).eotf)
                .isEqualTo(-1);
        assertWithMessage("all zero: an empty buffer, not a packet").that(hdrPrinted(new int[InfoFrames.DRM_LENGTH]).eotf)
                .isEqualTo(-1);
    }

    @Test
    void hdrMetadataBytes() {
        int[] pb = new int[InfoFrames.DRM_LENGTH + 1];
        pb[1] = 2;
        pb[18] = 0x40;
        assertWithMessage("only the white point's last byte set: not the zero metadata").that(hdr(pb).eotf).isEqualTo(-1);
        int[][] redY = {{8500, 39850}, {6550, 2300}, {35400, 50001}};
        assertWithMessage("red y past 0.5").that(hdr(drm(2, redY, 15635, 16450, 1, 1, 0, 0)).eotf).isEqualTo(-1);
        // header and checksum printed, two data bytes not: the header alone decides (InfoFrames.data)
        int[] full = drm(2, BT2020, 15635, 16450, 1000, 50, 1000, 400);
        int[] p = packet(InfoFrames.DRM_TYPE, InfoFrames.DRM_LENGTH, full);
        p[4 + 5] = -1;
        p[4 + 6] = -1;
        assertWithMessage("a primary's bytes missing: no metadata").that(hdrPrinted(p).eotf).isEqualTo(-1);
        p = packet(InfoFrames.DRM_TYPE, InfoFrames.DRM_LENGTH, full);
        p[4 + 22] = -1;
        p[4 + 26] = -1;
        HdmiRxInfo i = hdrPrinted(p);
        assertWithMessage("each field from its own two bytes: MaxCLL read, the minimum and MaxFALL not")
                .that(List.of(i.eotf, i.masterMax, i.masterMin, i.maxCll, i.maxFall))
                .containsExactly(2, 1000, 0, 1000, 0).inOrder();
    }

    @Test
    void spdNameBytes() {
        assertWithMessage("a blank inside the product").that(spd("Apple", "Apple TV", 1).sourceProduct).isEqualTo("Apple TV");
        assertWithMessage("the vendor's last byte names it").that(spd("       X", "PS5", 1).sourceVendor).isEqualTo("X");
        assertWithMessage("a vendor and no product").that(spd("Sony", "", 1).sourceVendor).isEqualTo("Sony");
        assertWithMessage("the product's last byte is checked too").that(spd("Sony", "ABCDEFGHIJKLMNO\u007f", 1).sourceVendor)
                .isNull();
        for (String vendor : new String[] {"    ", ""}) {
            HdmiRxInfo i = spd(vendor, "PS5", 1);
            assertWithMessage("vendor '%s': the packet is not read at all", vendor)
                    .that(Arrays.asList(i.sourceProduct, i.sourceKind)).containsExactly(null, 0).inOrder();
        }
    }

    @Test
    void toggleOpenedByHandThenHiddenComesBackWithThePin() {
        PanelToggle t = new PanelToggle();
        t.pin(true, true);
        assertThat(t.press()).isEqualTo(PanelMode.DETAIL);
        assertThat(t.hide()).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("opening the full panel is not closing it: the pin brings the card back")
                .that(t.pinTick(true, 0)).isEqualTo(PanelMode.COMPACT);
    }

    @Test
    void judderTopOfTheChipRead() {
        assertWithMessage("25.00 read in 0.01 Hz, 1 mHz above the chip's 24.97 (24.975) read").that(Judder.of(2500, 1, 2497, 1))
                .isEqualTo(Judder.JUDDER);
    }

    @Test
    void zeroVideoRateHasNoFormattedRate() {
        assertThat(SignalFormat.rateMilli(0, ',')).isEmpty();
    }

    @Test
    void milliNtscRangeEdges() {
        assertWithMessage("20 / 1.001 Hz read as 19.99").that(SignalFormat.milli(1999)).isEqualTo(19980L);
        assertWithMessage("300 / 1.001 Hz read as 299.71").that(SignalFormat.milli(29971)).isEqualTo(299700L);
        assertWithMessage("301 / 1.001 Hz is past the range: as read").that(SignalFormat.milli(30070)).isEqualTo(300700L);
    }
}
