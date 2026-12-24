// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Host tests of the HDMI receiver report: the parser against the real Z9X and Z9X HB captures and synthetic dumps, the
 * refresh and stale rules (FormatWatch), the pinned card (PanelToggle), the rows of the sheet, the port map.
 * System properties (test/build.gradle.kts): fixture = test/fixtures/z9x_hdmirx_ps5_4k60.txt, bridge.out = the bridge's
 * output on that capture (hdmirx_bridge_test.sh), hb.fixture = test/fixtures/hb_hdmirx_yuv420_4k60.txt, hb.bridge.out,
 * x50.fixtures = test/fixtures (the X50 generator captures x50_hdmirx_*.txt).
 */
public final class HdmiRxTest {
    /** The Z9X capture (-Dfixture) and the HB capture (-Dhb.fixture, null when not given), test/build.gradle.kts. */
    private static String capture, hb;
    /** The folder of the X50 generator captures (-Dx50.fixtures, null when not given). */
    private static String x50;

    @BeforeAll
    static void readCaptures() throws Exception {
        capture = new String(Files.readAllBytes(Paths.get(System.getProperty("fixture"))), StandardCharsets.UTF_8);
        String f = System.getProperty("hb.fixture");
        hb = f == null ? null : new String(Files.readAllBytes(Paths.get(f)), StandardCharsets.UTF_8);
        x50 = System.getProperty("x50.fixtures");
    }

    @Test
    void z9xCapture() {
        capture(capture);
    }

    @Test
    void z9xBridgeOutput() throws Exception {
        bridgeOutput(capture, "bridge.out");
    }

    @Test
    void hbCaptureGiven() {
        assertWithMessage("the HB capture is given").that(hb != null).isTrue();
    }

    @Test
    void hbCapture() {
        if (hb != null) hbCapture(hb);
    }

    @Test
    void hbBridgeOutput() throws Exception {
        if (hb != null) bridgeOutput(hb, "hb.bridge.out");
    }

    @Test
    void hbSheet() {
        if (hb != null) hbSheet(hb);
    }

    @Test
    void infoFrames() {
        if (hb != null) infoFrames(capture, hb);
    }

    @Test
    void x50CapturesGiven() {
        assertWithMessage("the X50 generator captures are given").that(x50 != null).isTrue();
    }

    @Test
    void x50Hdr() throws Exception {
        if (x50 != null) x50Hdr(x50);
    }

    @Test
    void z9xSheet() {
        sheet(capture);
    }

    /** The live capture, Z9X 2026-11-18: PS5 3840x2160 60 Hz, RGB, 12 bit, full range (TMDS 889 MHz = 1.5 x 592). */
    static void capture(String text) {
        HdmiRxInfo i = HdmiRxInfo.parse(text);
        assertWithMessage("capture parses").that(i != null).isTrue();
        if (i == null) return;
        assertWithMessage("active port: MStar port 2").that(i.port).isEqualTo(2);
        assertWithMessage("size from the IP block").that(i.width + "x" + i.height).isEqualTo("3840x2160");
        assertWithMessage("colour format RGB").that(i.format).isEqualTo(HdmiRxInfo.RGB);
        assertWithMessage("12 bit").that(i.depth).isEqualTo(12);
        assertWithMessage("AVI PB4: VIC 97 = 3840x2160p60").that(i.vic).isEqualTo(97);
        assertWithMessage("AVI PB2 M: 16:9").that(i.aspect).isEqualTo("16:9");
        assertWithMessage("C = no data: BT.709 by default for RGB").that(i.colorimetry).isEqualTo(HdmiRxInfo.BT709);
        assertWithMessage("marked as the default").that(i.colorimetryDefault).isTrue();
        assertWithMessage("AVI PB3 Q = 2: full range").that(i.quant).isEqualTo(HdmiRxInfo.FULL);
        assertWithMessage("usable").that(i.usable()).isTrue();
        assertWithMessage("same size as the HAL's 3840x2160")
                .that(i.sameSize(3840, 2160) && !i.sameSize(1920, 1080)).isTrue();
        // the AVI numbering: read as PB0.. the bytes would contradict the receiver's own lines
        int pb1AsByte1 = 0x28;
        assertWithMessage("Byte 1 read as PB1 would say YUV 4:2:2 (wrong): Byte 0 is PB1")
                .that(((pb1AsByte1 >> 5) & 3) == 1).isTrue();
        // the EDID of each port names its HDMI input: physical address in the HDMI VSDB (03 0C 00 AB CD)
        assertWithMessage("MStar port 2 EDID = HDMI 1 (1.0.0.0)").that(physical(text, "port2")).isEqualTo("1.0.0.0");
        assertWithMessage("MStar port 0 EDID = HDMI 2 (2.0.0.0)").that(physical(text, "port0")).isEqualTo("2.0.0.0");
        assertWithMessage("the eARC output is MStar port 2 (HDMI 1 is the eARC port)")
                .that(text.matches("(?s).*u8EARCOutputPort\\s+2->.*")).isTrue();
        assertWithMessage("no change flag in the dump: eARC flags only, no AVI checksum PB0")
                .that(text.matches("(?s).*bCapChangeFlag\\s+0.*") && !text.contains("AVI packet Byte 13")).isTrue();
        assertWithMessage("the GC packet names 12 bit, the receiver's own field does not")
                .that(text.contains("Color depth 12bit")
                && text.matches("(?s).*u8Colordepth\\s+Unknow.*")).isTrue();
    }

    /**
     * The live capture, Z9X HB G0130 2026-11-18 (Lumen beta18 trial, plain root cat of the node): 3840x2160 60 Hz
     * YUV 4:2:0, 10 bit, BT.2020, limited, HDR packet present, on MStar port 1 = HDMI 2.
     */
    static void hbCapture(String text) {
        HdmiRxInfo i = HdmiRxInfo.parse(text);
        assertWithMessage("HB capture parses").that(i != null).isTrue();
        if (i == null) return;
        assertWithMessage("HB: the capture is BT.2020 HDR10 from a console: colour space label 1")
                .that(i.colorSpaceLabel()).isEqualTo(1);
        assertWithMessage("HB: active port MStar 1 (Active HDMI Port 1, IP1 ucHDMIInfoSource 1)")
                .that(i.port).isEqualTo(1);
        assertWithMessage("HB: the IP block's size is not the picture")
                .that(text.matches("(?s).*IP1 Info.*\\] HDE: 1919\\s.*\\] VDE: 9\\s.*")).isTrue();
        assertWithMessage("HB: size from the port section (4:2:0 halves the width)")
                .that(i.width + "x" + i.height).isEqualTo("1920x2160");
        assertWithMessage("HB: same size as the HAL's 3840x2160")
                .that(i.sameSize(3840, 2160) && !i.sameSize(1920, 1080)).isTrue();
        assertWithMessage("HB: YUV 4:2:0").that(i.format).isEqualTo(HdmiRxInfo.YUV420);
        assertWithMessage("HB: 10 bit from u8Colordepth (the GC field says not indicated)").that(i.depth).isEqualTo(10);
        assertWithMessage("HB: AVI PB4 VIC 97 = 3840x2160p60").that(i.vic).isEqualTo(97);
        assertWithMessage("HB: AVI PB2 M 16:9").that(i.aspect).isEqualTo("16:9");
        assertWithMessage("HB: AVI C = 3, EC = 6: BT.2020").that(i.colorimetry).isEqualTo(HdmiRxInfo.BT2020);
        assertWithMessage("HB: BT.2020 is sent, not a default").that(!i.colorimetryDefault).isTrue();
        assertWithMessage("HB: AVI PB5 YQ = 0: limited").that(i.quant).isEqualTo(HdmiRxInfo.LIMITED);
        // the depth rule against the link itself: HDMI 2.0 40x mode sends the TMDS clock at a quarter of the character
        // rate; the pixel clock of the 4:2:0 timing is HTT x VTT x 60 of the port section
        int tmds = num(text, "Mstar HDMI port1 Info", "TMDS clock rate:(\\d+)M");
        int htt = num(text, "Mstar HDMI port1 Info", "HTT: (\\d+)  VTT");
        int vtt = num(text, "Mstar HDMI port1 Info", "VTT: (\\d+)\\s");
        double ratio = tmds * 4.0 / (htt * (double) vtt * 60 / 1e6);
        assertWithMessage("HB: the link carries 10 bit (TMDS " + tmds + " MHz x 4 / pixel " + htt + "x" + vtt + "x60 = " + ratio + ")")
                .that(Math.abs(ratio - 1.25) < 0.02).isTrue();
        assertWithMessage("HB: 40x mode").that(text.contains("HDMI 2.0 timing 40x mode")).isTrue();
        assertWithMessage("HB: GC depth not indicated, receiver says 10 bit")
                .that(text.contains("Color depth not indicated or default as 8bit")
                && text.matches("(?s).*u8Colordepth\\s+10-bit.*")).isTrue();
        assertWithMessage("HB: MStar port 0 EDID = HDMI 1 (1.0.0.0)")
                .that(physical(text, "port0")).isEqualTo("1.0.0.0");
        assertWithMessage("HB: MStar port 1 EDID = HDMI 2 (2.0.0.0)")
                .that(physical(text, "port1")).isEqualTo("2.0.0.0");
        assertWithMessage("HB: the eARC output is MStar port 0 (HDMI 1 is the eARC port)")
                .that(text.matches("(?s).*u8EARCOutputPort\\s+0->.*")).isTrue();
        int[] map = SignalItems.ports("hdmi_format\tMDB HDMIRX bridge ports=1:0,2:1\tnote\n");
        assertWithMessage("HB map: HDMI 2 = MStar 1").that(SignalItems.port(map, 2)).isEqualTo(1);
        assertWithMessage("HB map: HDMI 1 = MStar 0").that(SignalItems.port(map, 1)).isEqualTo(0);
        assertWithMessage("HB: the read costs the receiver lock ~0.4 s (why the CHANGELOG warns)")
                .that(text.contains("hold _msAPI_XC_Mutex for 359ms") && text.contains("hold _msAPI_XC_Mutex for 393ms"))
                .isTrue();
    }

    /** First number of {@code rx} after {@code from}. */
    static int num(String text, String from, String rx) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(rx).matcher(text.substring(text.indexOf(from)));
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    /**
     * The HDR packet (HB: byte-swapped words, BT.2020 / D65 / 1000 and 0.005 cd/m2, checksum 0x0d), the SPD packet (Z9X:
     * "SCEI" "PS5", a game console; HB: no layout explains its bytes, so nothing) and the link (Z9X FRL 8G x 4, HB TMDS
     * above 3.4 Gbit/s), from the two real captures, then the rows the full panel shows for them.
     */
    static void infoFrames(String z9x, String hb) {
        HdmiRxInfo h = HdmiRxInfo.parse(hb);
        assertWithMessage("HB HDR packet: EOTF PQ").that(h.eotf).isEqualTo(2);
        assertWithMessage("HB mastering peak 1000 cd/m2").that(h.masterMax).isEqualTo(1000);
        assertWithMessage("HB mastering black 0.005 cd/m2").that(h.masterMin).isEqualTo(50);
        assertWithMessage("HB mastering primaries BT.2020").that(h.masterPrimaries).isEqualTo(HdmiRxInfo.BT2020);
        assertWithMessage("HB MaxCLL not told").that(h.maxCll).isEqualTo(0);
        assertWithMessage("HB MaxFALL not told (its high byte solved from the checksum)").that(h.maxFall).isEqualTo(0);
        assertWithMessage("HB SPD bytes explained by no layout: no device").that(h.sourceVendor).isEqualTo(null);
        assertWithMessage("HB link: TMDS above 3.4 Gbit/s").that(h.link).isEqualTo(HdmiRxInfo.LINK_TMDS20);
        HdmiRxInfo z = HdmiRxInfo.parse(z9x);
        assertWithMessage("Z9X SDR capture: no HDR packet").that(z.eotf).isEqualTo(-1);
        assertWithMessage("Z9X SPD vendor").that(z.sourceVendor).isEqualTo("SCEI");
        assertWithMessage("Z9X SPD product").that(z.sourceProduct).isEqualTo("PS5");
        assertWithMessage("Z9X SPD kind: game").that(z.sourceKind).isEqualTo(8);
        assertWithMessage("Z9X link FRL").that(z.link).isEqualTo(HdmiRxInfo.LINK_FRL);
        assertWithMessage("Z9X link 8 Gbit/s x 4").that(z.frlGbps + "x" + z.frlLanes).isEqualTo("8x4");

        Set<SignalItem> items = EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDR, SignalItem.HDMI_FORMAT);
        SignalValues v = new SignalValues();
        v.port = 2; v.width = 3840; v.height = 2160; v.rateCenti = 6000; v.dvi = false; v.hdrType = 1; v.rx = h;
        String rows = SignalSheet.build(v, items, SignalTest.WORDS).valueRows().toString();
        assertWithMessage("HB panel: mastering 1000 nits BT.2020, black 0.005 (" + rows + ")")
                .that(rows.contains("r_mastering = nits|1000, BT.2020 (master_min|0" + SignalTest.WORDS.decimal() + "005)"))
                .isTrue();
        assertWithMessage("HB panel: no content light row when the source told none")
                .that(!rows.contains("r_light")).isTrue();
        assertWithMessage("HB panel: link on the connection row")
                .that(rows.contains("r_link = link_hdmi (link_tmds20)")).isTrue();
        v.hdrType = 0;
        String sdrHal = SignalSheet.build(v, items, SignalTest.WORDS).valueRows().toString();
        assertWithMessage("HAL says SDR beside a PQ packet on screen: HDR10 with its mastering row (" + sdrHal + ")")
                .that(sdrHal.contains("r_hdr = hdr_hdr10 (color_projector|hdr_sdr)") && sdrHal.contains("r_mastering"))
                .isTrue();
        SignalValues zv = new SignalValues();
        zv.port = 1; zv.width = 3840; zv.height = 2160; zv.rateCenti = 6000; zv.dvi = false; zv.hdrType = 0; zv.rx = z;
        String zr = SignalSheet.build(zv, items, SignalTest.WORDS).valueRows().toString();
        assertWithMessage("Z9X panel: source device SCEI PS5, a game console (" + zr + ")")
                .that(zr.contains("r_device = SCEI PS5 (kind_game)")).isTrue();
        assertWithMessage("Z9X panel: link FRL 8 x 4").that(zr.contains("r_link = link_hdmi (link_frl|8|4)")).isTrue();
        // the PS5 on FRL 8 x 4 while the Z9X's stock setting reads Enhanced (HDMI 2.0): the link is HDMI 2.1
        zv.edid = "2.0";
        Set<SignalItem> withEdid = EnumSet.copyOf(items);
        withEdid.add(SignalItem.EDID);
        SignalSheet zs = SignalSheet.build(zv, withEdid, SignalTest.WORDS);
        assertWithMessage("Z9X capture, setting Enhanced: chip and row HDMI 2.1 (" + zs.chips + ")")
                .that(zs.chips.toString().contains("edid_21")
                && zs.valueRows().toString().contains("r_edid = edid_21")).isTrue();
        v.edid = "2.0";
        v.hdrType = 1;
        SignalSheet hs = SignalSheet.build(v, withEdid, SignalTest.WORDS);
        assertWithMessage("HB capture on TMDS, setting Enhanced: HDMI 2.0 (" + hs.chips + ")")
                .that(hs.chips.toString().contains("edid_20")
                && hs.valueRows().toString().contains("r_edid = edid_20")).isTrue();
        assertWithMessage("Z9X panel: no mastering row for SDR").that(!zr.contains("r_mastering")).isTrue();
    }

    /** A DCI-P3 HDR10 packet with MaxCLL 1200 and MaxFALL 400: PB0 checksum, PB1 EOTF 2, PB2 0, PB3..PB26. */
    static int[] drmPacket() {
        int[] pb = new int[27];
        pb[1] = 2;
        int[] f = {13250, 34500, 7500, 3000, 34000, 16000, 15635, 16450, 1000, 50, 1200, 400};
        for (int i = 0; i < f.length; i++) { pb[3 + 2 * i] = f[i] & 0xFF; pb[4 + 2 * i] = f[i] >> 8; }
        int sum = 0x87 + 1 + 26;
        for (int k = 1; k < pb.length; k++) sum += pb[k];
        pb[0] = (256 - (sum & 0xFF)) & 0xFF;
        return pb;
    }

    /** 28 printed bytes of a 26-byte packet in {@code layout}: HB0..HB2 = 0x87, 1, 26. */
    static int[] print(int[] pb, PacketLayout layout) { return print(pb, layout, 28); }

    /** {@code n} printed bytes (a driver that prints more than the 28 of the HB). */
    static int[] print(int[] pb, PacketLayout layout, int n) {
        int[] stream;
        switch (layout) {
            case SWAPPED: case FROM_HEADER1: stream = cat(new int[] {1, 26}, pb); break;
            case HEADER_PAD: stream = cat(new int[] {0x87, 1, 26, 0}, pb); break;
            default: stream = java.util.Arrays.copyOfRange(pb, 1, pb.length); break;
        }
        int[] out = new int[n];
        for (int j = 0; j < out.length; j++) {
            int from = layout == PacketLayout.SWAPPED ? j ^ 1 : j;
            out[j] = from < stream.length ? stream[from] : 0;
        }
        return out;
    }

    static int[] cat(int[] a, int[] b) {
        int[] c = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, c, a.length, b.length);
        return c;
    }

    static String hdrDump(int[] printed) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < printed.length; k++) {
            b.append("[ 1.1] HDR packet Byte ").append(k).append(": 0x").append(Integer.toHexString(printed[k])).append(" \n");
        }
        return b.toString();
    }

    /**
     * a tester's X50 Ultra (beta24) with a PGenerator+ on HDMI 3, an earlier change (2026-12-01): the bridge's own answers for
     * 1080p60 HDR10 (PQ, DCI-P3 mastering 1000 and 0.005 cd/m2, MaxCLL 1000, MaxFALL 400) sent as YUV 4:4:4 10 bit
     * and RGB 10 bit, where the vendor's getHdrType read 0 (its MI_DISP HDR type, libporting PlatformPicture::getHdrType)
     * while the packet came in and the picture took the PQ curve, as YUV 4:2:2 where it read 1, and RGB 10 bit SDR
     * sent right after an HDR10 case: the dump prints a packet only while the receiver gets it (no HDR packet there).
     */
    static void x50Hdr(String dir) throws Exception {
        HdmiRxInfo y444 = HdmiRxInfo.parse(read(dir, "x50_hdmirx_hdr10_yuv444_10bit.txt"));
        HdmiRxInfo rgb = HdmiRxInfo.parse(read(dir, "x50_hdmirx_hdr10_rgb_10bit.txt"));
        HdmiRxInfo y422 = HdmiRxInfo.parse(read(dir, "x50_hdmirx_hdr10_yuv422_10bit.txt"));
        HdmiRxInfo sdr = HdmiRxInfo.parse(read(dir, "x50_hdmirx_sdr_rgb_10bit.txt"));
        assertWithMessage("X50 4:4:4 10 bit: YUV 4:4:4, 10 bit, BT.2020")
                .that(y444.format + " " + y444.depth + " " + y444.colorimetry).isEqualTo("yuv444 10 bt2020");
        assertWithMessage("X50 HDR packet (from HB1): EOTF PQ").that(y444.eotf).isEqualTo(2);
        assertWithMessage("X50 mastering 1000 / 0.005 DCI-P3")
                .that(y444.masterMax + "/" + y444.masterMin + " " + y444.masterPrimaries).isEqualTo("1000/50 p3");
        assertWithMessage("X50 MaxCLL 1000, MaxFALL 400 (its high byte solved from the checksum)")
                .that(y444.maxCll + "/" + y444.maxFall).isEqualTo("1000/400");
        assertWithMessage("X50 RGB 10 bit: the same packet")
                .that(rgb.format + " " + rgb.depth + " " + rgb.eotf).isEqualTo("rgb 10 2");
        assertWithMessage("X50 4:2:2: the same packet").that(y422.format + " " + y422.eotf).isEqualTo("yuv422 2");
        assertWithMessage("X50 SDR right after HDR10: no packet").that(sdr.eotf).isEqualTo(-1);

        Set<SignalItem> items = EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDR, SignalItem.HDMI_FORMAT);
        SignalValues v = new SignalValues();
        v.port = 3; v.width = 1920; v.height = 1080; v.rateCenti = 6000; v.dvi = false;
        for (HdmiRxInfo rx : new HdmiRxInfo[] {y444, rgb}) {
            v.hdrType = 0; v.rx = rx;
            SignalSheet s = SignalSheet.build(v, items, SignalTest.WORDS);
            String rows = s.valueRows().toString();
            assertWithMessage("X50 " + rx.format + " 10 bit HDR10, vendor SDR: the card chip (the reported bug)")
                    .that(chip(s)).isEqualTo("*hdr_hdr10");
            assertWithMessage("  card row HDR10 (" + s.cardRows + ")")
                    .that(s.cardRows.toString().contains("r_hdr = hdr_hdr10]")).isTrue();
            assertWithMessage("  full row HDR10 with the projector's own word (" + rows + ")")
                    .that(rows.contains("r_hdr = hdr_hdr10 (color_projector|hdr_sdr)")).isTrue();
            assertWithMessage("  mastering and content light rows")
                    .that(rows.contains("r_mastering = nits|1000, DCI-P3")
                    && rows.contains("r_light = light_both|1000|400")).isTrue();
        }
        v.hdrType = 1; v.rx = y422;
        String agreed = SignalSheet.build(v, items, SignalTest.WORDS).valueRows().toString();
        assertWithMessage("X50 4:2:2, vendor HDR10: HDR10 without a note (" + agreed + ")")
                .that(agreed.contains("r_hdr = hdr_hdr10,")).isTrue();
        v.hdrType = 0; v.rx = sdr;
        SignalSheet plain = SignalSheet.build(v, items, SignalTest.WORDS);
        assertWithMessage("X50 SDR after HDR10: SDR").that(chip(plain)).isEqualTo("hdr_sdr");
        assertWithMessage("  no mastering row").that(!plain.valueRows().toString().contains("r_mastering")).isTrue();
        // the packet only names PQ and HLG: the vendor's more exact kinds stay (Dolby Vision, HDR10+, HDR Vivid)
        v.rx = y444;
        v.hdrType = 5;
        assertWithMessage("vendor HDR10+ beside the PQ packet: HDR10+")
                .that(chip(SignalSheet.build(v, items, SignalTest.WORDS))).isEqualTo("*hdr_hdr10_plus");
        v.hdrType = 2;
        assertWithMessage("vendor Dolby Vision: Dolby Vision")
                .that(chip(SignalSheet.build(v, items, SignalTest.WORDS))).isEqualTo("*hdr_dolby");
        v.hdrType = null;
        assertWithMessage("vendor HDR kind not read: the packet's")
                .that(chip(SignalSheet.build(v, items, SignalTest.WORDS))).isEqualTo("*hdr_hdr10");
        v.hdrType = 0;
        v.width = 3840; v.height = 2160;
        assertWithMessage("a report of another size (stale): the vendor's SDR")
                .that(chip(SignalSheet.build(v, items, SignalTest.WORDS))).isEqualTo("hdr_sdr");
        v.width = 1920; v.height = 1080;
        Set<SignalItem> noBridge = EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDR);
        assertWithMessage("model without the bridge: the vendor's SDR")
                .that(chip(SignalSheet.build(v, noBridge, SignalTest.WORDS))).isEqualTo("hdr_sdr");
        Set<SignalItem> noHdr = EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDMI_FORMAT);
        assertWithMessage("model without the HDR item: no HDR row")
                .that(!SignalSheet.build(v, noHdr, SignalTest.WORDS).valueRows().toString().contains("r_hdr")).isTrue();
        v.port = 0;
        assertWithMessage("over the projector's apps: no HDR row")
                .that(!SignalSheet.build(v, items, SignalTest.WORDS).valueRows().toString().contains("r_hdr")).isTrue();
        v.port = 3;
        // HLG and the other EOTFs of CTA-861.3 (0 SDR gamma, 1 HDR gamma): only PQ and HLG name a kind
        assertWithMessage("EOTF HLG: HLG").that(SignalFormat.hdrType(0, eotf(3))).isEqualTo((Integer) 4);
        assertWithMessage("EOTF SDR gamma: the vendor's SDR")
                .that(SignalFormat.hdrType(0, eotf(0))).isEqualTo((Integer) 0);
        assertWithMessage("EOTF HDR gamma: the vendor's SDR")
                .that(SignalFormat.hdrType(0, eotf(1))).isEqualTo((Integer) 0);
        assertWithMessage("no packet: the vendor's").that(SignalFormat.hdrType(0, eotf(-1))).isEqualTo((Integer) 0);
        assertWithMessage("no report: the vendor's").that(SignalFormat.hdrType(0, null)).isEqualTo((Integer) 0);
        assertWithMessage("vendor HLG beside a PQ packet: HLG")
                .that(SignalFormat.hdrType(4, eotf(2))).isEqualTo((Integer) 4);
        // the vendor's kind not read yet (the panel builds before its first HDR read) beside a report without a PQ or
        // HLG packet: no kind, never a crash (the host replay of the live X50 reads, 2026-12-01)
        assertWithMessage("vendor not read, no packet: none")
                .that(SignalFormat.hdrType(null, eotf(-1))).isEqualTo(null);
        assertWithMessage("vendor not read, SDR gamma packet: none")
                .that(SignalFormat.hdrType(null, eotf(0))).isEqualTo(null);
        assertWithMessage("vendor not read, HLG packet: HLG")
                .that(SignalFormat.hdrType(null, eotf(3))).isEqualTo((Integer) 4);
        v.hdrType = null; v.rx = sdr;
        SignalSheet unread = SignalSheet.build(v, items, SignalTest.WORDS);
        assertWithMessage("vendor not read, SDR report: the sheet builds, no HDR row")
                .that(!unread.valueRows().toString().contains("r_hdr")).isTrue();
    }

    /** The card's first chip (the HDR kind), "" when it has none. */
    static String chip(SignalSheet s) { return s.chips.isEmpty() ? "" : s.chips.get(0).toString(); }

    static HdmiRxInfo eotf(int e) {
        HdmiRxInfo i = new HdmiRxInfo();
        i.eotf = e;
        return i;
    }

    static String read(String dir, String name) throws Exception {
        return new String(Files.readAllBytes(Paths.get(dir, name)), StandardCharsets.UTF_8);
    }

    /**
     * No HDR capture of the Z9X or the X50 family exists: whatever layout their receiver prints, the packet decodes
     * only when it proves that layout, and to the same values; a broken checksum or a foreign buffer gives nothing.
     */
    @Test
    void layouts() {
        String base = dump(2, "YUV444", "10bit", 0x40, 0xE8, 0x60, 0x61, 0x00);
        for (PacketLayout l : PacketLayout.values()) {
            HdmiRxInfo i = HdmiRxInfo.parse(base.replace("[ 1.1] Receive AVI packet", hdrDump(print(drmPacket(), l))
                    + "[ 1.1] Receive AVI packet"));
            assertWithMessage(l + ": EOTF PQ").that(i.eotf).isEqualTo(2);
            assertWithMessage(l + ": primaries DCI-P3").that(i.masterPrimaries).isEqualTo(HdmiRxInfo.P3);
            assertWithMessage(l + ": mastering 1000 / 0.005")
                    .that(i.masterMax + "/" + i.masterMin).isEqualTo("1000/50");
            // the header-and-pad layout prints PB0..PB23 only: MaxCLL and MaxFALL stay untold
            assertWithMessage(l + ": content light")
                    .that(i.maxCll + "/" + i.maxFall).isEqualTo(l == PacketLayout.HEADER_PAD ? "0/0" : "1200/400");
        }
        // with every byte printed the checksum is tested (28 bytes leave one byte to solve from it, nothing to test)
        HdmiRxInfo full = HdmiRxInfo.parse(base.replace("[ 1.1] Receive AVI packet",
                hdrDump(print(drmPacket(), PacketLayout.FROM_HEADER1, 29)) + "[ 1.1] Receive AVI packet"));
        assertWithMessage("29 bytes from HB1, checksum right: MaxFALL").that(full.maxFall).isEqualTo(400);
        int[] bad = drmPacket();
        bad[0] ^= 1;
        for (PacketLayout l : new PacketLayout[] {PacketLayout.SWAPPED, PacketLayout.FROM_HEADER1}) {
            HdmiRxInfo broken = HdmiRxInfo.parse(base.replace("[ 1.1] Receive AVI packet", hdrDump(print(bad, l, 30))
                    + "[ 1.1] Receive AVI packet"));
            assertWithMessage(l + ", all bytes printed, a wrong checksum: no metadata").that(broken.eotf).isEqualTo(-1);
        }
        int[] junk = new int[28];
        for (int k = 0; k < junk.length; k++) junk[k] = (k * 73 + 41) & 0xFF;
        assertWithMessage("a foreign buffer: no metadata")
                .that(HdmiRxInfo.parse(base.replace("[ 1.1] Receive AVI packet", hdrDump(junk)
                + "[ 1.1] Receive AVI packet")).eotf).isEqualTo(-1);
        String spd = "[ 1.1] SPD packet Byte 0: 0x4e \n[ 1.1] SPD packet Byte 1: 0x56 \n[ 1.1] SPD packet Byte 2: 0x0 \n";
        StringBuilder rest = new StringBuilder();
        String product = "SHIELD";
        for (int k = 3; k <= 24; k++) {
            int c = k == 24 ? 1 : k >= 8 && k - 8 < product.length() ? product.charAt(k - 8) : 0;
            rest.append("[ 1.1] SPD packet Byte ").append(k).append(": 0x").append(Integer.toHexString(c)).append(" \n");
        }
        HdmiRxInfo sh = HdmiRxInfo.parse(base.replace("[ 1.1] Receive AVI packet", spd + rest + "[ 1.1] Receive AVI packet"));
        assertWithMessage("SPD from PB1: NV SHIELD, a set-top box")
                .that(sh.sourceVendor + "/" + sh.sourceProduct + "/" + sh.sourceKind).isEqualTo("NV/SHIELD/1");
        HdmiRxInfo tm = HdmiRxInfo.parse(base.replace("[ 1.2] =", "[ 1.1] u8FRLRate      0   is   LEGACY\n[ 1.2] ="));
        assertWithMessage("LEGACY: TMDS").that(tm.link).isEqualTo(HdmiRxInfo.LINK_TMDS);
        HdmiRxInfo fr = HdmiRxInfo.parse(base.replace("[ 1.2] =", "[ 1.1] u8FRLRate      6   is   FRL_12G_4L\n[ 1.2] ="));
        assertWithMessage("FRL_12G_4L").that(fr.link + " " + fr.frlGbps + "x" + fr.frlLanes).isEqualTo("frl 12x4");
    }

    /** The HB card: the maintainer's order with the HB receiver's values. */
    static void hbSheet(String capture) {
        SignalValues v = new SignalValues();
        v.port = 2; v.width = 3840; v.height = 2160; v.rateCenti = 6000; v.interlaced = false; v.dvi = false;
        v.hdrType = 1; v.range = "auto";
        v.rx = HdmiRxInfo.parse(capture);
        Set<SignalItem> items = EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDR, SignalItem.RANGE, SignalItem.HDMI_FORMAT);
        String rows = SignalSheet.build(v, items, SignalTest.WORDS).cardRows.toString();
        assertWithMessage("HB card: 4:2:0, limited, BT.2020, 10 bit (" + rows + ")")
                .that(rows.contains("r_color_format = YUV 4:2:0")
                && rows.contains("r_range = range_auto_limited") && rows.contains("r_colorimetry = BT.2020")
                && rows.contains("r_depth = depth_bits|10")).isTrue();
    }

    /**
     * Which depth field wins: the GC packet's deep colour field when it names a depth, else the receiver's u8Colordepth,
     * else nothing (4:2:2 still reads 12 bit, the HDMI container).
     */
    @Test
    void depthRule() {
        String base = dump(1, "YUV444", null, 0x40, 0x08, 0x00, 0x10, 0x00);
        String gc12rx10 = base.replace("[ 1.1] Receive AVI", "[ 1.1] Color depth 12bit\n[ 1.1] Receive AVI")
                .replace("[ 1.2] =", "[ 1.1] u8Colordepth             10-bit\n[ 1.2] =");
        assertWithMessage("GC names 12, receiver 10: the GC wins").that(HdmiRxInfo.parse(gc12rx10).depth).isEqualTo(12);
        String none10 = base.replace("[ 1.1] Receive AVI", "[ 1.1] Color depth not indicated or default as 8bit\n[ 1.1] Receive AVI")
                .replace("[ 1.2] =", "[ 1.1] u8Colordepth             10-bit\n[ 1.2] =");
        assertWithMessage("GC not indicated, receiver 10: 10").that(HdmiRxInfo.parse(none10).depth).isEqualTo(10);
        String noneUnknown = none10.replace("10-bit", "Unknow");
        assertWithMessage("GC not indicated, receiver unknown: no depth row (never a guessed 8)")
                .that(HdmiRxInfo.parse(noneUnknown).depth).isEqualTo(0);
        assertWithMessage("receiver only: its depth")
                .that(HdmiRxInfo.parse(base.replace("[ 1.2] =", "[ 1.1] u8Colordepth 12-bit\n[ 1.2] =")).depth)
                .isEqualTo(12);
        String ip0 = "[ 1.0] ----------------  Mstar HDMI IP0";
        String port1 = "[ 1.0] ----------------  Mstar HDMI port1 Info -----------------\n";
        HdmiRxInfo none = HdmiRxInfo.parse(base.replace(ip0, port1 + "[ 1.0] HDE: 1  VDE: 1\n" + ip0));
        assertWithMessage("a 1 x 1 port size (no picture) leaves the IP block's")
                .that(none.width + "x" + none.height).isEqualTo("3840x2160");
        HdmiRxInfo scaler = HdmiRxInfo.parse(base.replace(ip0, port1 + "[ 1.0] HDE: 5760  VDE: 2160\n"
                + "[ 1.0] HDE: 1920  VDE: 1080\n" + ip0));
        assertWithMessage("the active port's last size line wins over the IP block")
                .that(scaler.width + "x" + scaler.height).isEqualTo("1920x1080");
        HdmiRxInfo other = HdmiRxInfo.parse(base.replace(ip0, "[ 1.0] ----------------  Mstar HDMI port2 Info -----------------\n"
                + "[ 1.0] HDE: 1920  VDE: 1080\n" + ip0));
        assertWithMessage("another port's size line is not taken")
                .that(other.width + "x" + other.height).isEqualTo("3840x2160");
    }

    /** The bridge's filtered file (test/hdmirx_bridge_test.sh wrote it from the same capture) decodes the same. */
    static void bridgeOutput(String capture, String prop) throws Exception {
        String p = System.getProperty(prop);
        if (p == null) return;
        String f = new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
        assertWithMessage("bridge file starts with its token").that(f.startsWith("token ")).isTrue();
        assertWithMessage("bridge file: no EDID rows, no HDCP, no other driver")
                .that(!f.matches("(?s).*\\n[0-9A-F]{2}: [0-9A-F]{2} .*")
                && !f.contains("HDCP") && !f.contains("PQ_DBG") && !f.contains("avc:")).isTrue();
        assertWithMessage("bridge file decodes like the capture")
                .that(String.valueOf(HdmiRxInfo.parse(f))).isEqualTo(String.valueOf(HdmiRxInfo.parse(capture)));
        assertWithMessage("bridge file is small").that(f.length() < 6000).isTrue();
    }

    /** The EDID rows of a port section joined (the VSDB may wrap to the next row, as on the HB). */
    static String physical(String text, String port) {
        int at = text.indexOf("Mstar HDMI " + port + " Info");
        StringBuilder edid = new StringBuilder();
        java.util.regex.Matcher row = java.util.regex.Pattern.compile("\\] [0-9A-F]{2}: ((?:[0-9A-F]{2} ?){16})")
                .matcher(text.substring(at, text.indexOf("Info", at + 30)));
        while (row.find()) edid.append(row.group(1).trim()).append(' ');
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("03 0C 00 ([0-9A-F])([0-9A-F]) ([0-9A-F])([0-9A-F])")
                .matcher(edid);
        return m.find() ? m.group(1) + "." + m.group(2) + "." + m.group(3) + "." + m.group(4) : null;
    }

    /** A receiver dump in the capture's layout. */
    static String dump(int active, String space, String depth, int... avi) {
        StringBuilder b = new StringBuilder();
        b.append("[ 1.0] ----------------  Mstar HDMI port0 Info -----------------\n");
        b.append("[ 1.0] Active HDMI Port ").append(active).append("->(0 1 2 3)\n");
        b.append("[ 1.0] ----------------  Mstar HDMI IP0 Info -----------------\n[ 1.0] Signal invalid\n");
        b.append("[ 1.1] [PQ] PQ_DBG_ERROR noise of another driver\n");
        b.append("[ 1.1] ----------------  Mstar HDMI IP").append(active).append(" Info -----------------\n");
        b.append("[ 1.1] HDE: 3840\n[ 1.1] VDE: 2160\n");
        if (space != null) b.append("[ 1.1] Color space ").append(space).append("\n");
        if (depth != null) b.append("[ 1.1] Color depth ").append(depth).append("\n");
        b.append("[ 1.1] Receive AVI packet\n");
        for (int k = 0; k < avi.length; k++) {
            b.append("[ 1.1] AVI packet Byte ").append(k).append(": 0x").append(Integer.toHexString(avi[k])).append(" \n");
        }
        b.append("[ 1.1] ---------------- HDMI Utopia PollingInfo HDMI IP ").append(active).append(" status ----------------\n");
        b.append("[ 1.1] ucHDMIInfoSource         ").append(active).append("->(0 1 2 3)\n");
        b.append("[ 1.2] ============= eARC Start===============\n");
        return b.toString();
    }

    @Test
    void synthetic() {
        // HDR10 from a console: YUV 4:2:2 10 bit, BT.2020 (C=3, EC=6), limited (YQ 0), VIC 97
        HdmiRxInfo h = HdmiRxInfo.parse(dump(2, "YUV422", "10bit", 0x20, 0xE8, 0x60, 0x61, 0x00));
        assertWithMessage("HDR10 422: format").that(h.format).isEqualTo(HdmiRxInfo.YUV422);
        assertWithMessage("HDR10 422: the receiver's 10 bit kept").that(h.depth).isEqualTo(10);
        assertWithMessage("HDR10 422: BT.2020").that(h.colorimetry).isEqualTo(HdmiRxInfo.BT2020);
        assertWithMessage("HDR10 422: not a default").that(!h.colorimetryDefault).isTrue();
        assertWithMessage("HDR10 422: YQ 0 limited").that(h.quant).isEqualTo(HdmiRxInfo.LIMITED);
        assertWithMessage("4:2:2 with 8 bit reported: HDMI carries 12")
                .that(HdmiRxInfo.parse(dump(2, "YUV422", "8bit", 0x20, 0xA8, 0x00, 0x10, 0x00)).depth).isEqualTo(12);
        HdmiRxInfo y = HdmiRxInfo.parse(dump(1, null, null, 0x40, 0xA8, 0x00, 0x10, 0x40));
        assertWithMessage("no Color space line: AVI Y = 2 is 4:4:4").that(y.format).isEqualTo(HdmiRxInfo.YUV444);
        assertWithMessage("C = 2: BT.709").that(y.colorimetry).isEqualTo(HdmiRxInfo.BT709);
        assertWithMessage("YQ = 1: full").that(y.quant).isEqualTo(HdmiRxInfo.FULL);
        assertWithMessage("no depth line and no GC: unknown").that(y.depth).isEqualTo(0);
        assertWithMessage("YUV420 line")
                .that(HdmiRxInfo.parse(dump(2, "YUV420", "8bit", 0x60, 0xA8, 0, 0x61, 0)).format)
                .isEqualTo(HdmiRxInfo.YUV420);
        HdmiRxInfo h420 = new HdmiRxInfo();
        h420.format = HdmiRxInfo.YUV420; h420.width = 1920; h420.height = 2160;
        assertWithMessage("4:2:0 at half width still matches 3840x2160").that(h420.sameSize(3840, 2160)).isTrue();
        assertWithMessage("RGB Q 0, VIC 0 (a PC mode): full")
                .that(HdmiRxInfo.parse(dump(2, "RGB444", "8bit", 0, 0, 0, 0, 0)).quant).isEqualTo(HdmiRxInfo.FULL);
        assertWithMessage("RGB Q 0, VIC 16 (a video mode): limited")
                .that(HdmiRxInfo.parse(dump(2, "RGB444", "8bit", 0, 0x28, 0, 16, 0)).quant)
                .isEqualTo(HdmiRxInfo.LIMITED);
        assertWithMessage("RGB Q 1: limited")
                .that(HdmiRxInfo.parse(dump(2, "RGB444", "8bit", 0, 0x28, 0x04, 97, 0)).quant)
                .isEqualTo(HdmiRxInfo.LIMITED);
        String vsif = dump(2, "RGB444", "8bit", 0, 0, 0, 0, 0).replace("[ 1.2] =====",
                "[ 1.1] VS packet Byte 0: 0x81 \n[ 1.1] VS packet Byte 4: 0x0 \n[ 1.1] VS packet Byte 5: 0x3 \n"
                        + "[ 1.1] VS packet Byte 6: 0xc \n[ 1.1] VS packet Byte 7: 0x0 \n[ 1.1] VS packet Byte 8: 0x20 \n[ 1.2] =====");
        assertWithMessage("RGB Q 0, VIC 0 with an HDMI 1.4 HDMI_VIC (4K30): limited")
                .that(HdmiRxInfo.parse(vsif).quant).isEqualTo(HdmiRxInfo.LIMITED);
        assertWithMessage("EC 7 without PB14: unknown, no guess")
                .that(HdmiRxInfo.parse(dump(2, "RGB444", "8bit", 0, 0xE8, 0x70, 97, 0)).colorimetry).isEqualTo(null);
        assertWithMessage("EC 7 with ACE 0 in PB14: DCI-P3")
                .that(HdmiRxInfo.parse(dump(2, "RGB444", "8bit", 0, 0xE8, 0x70, 97, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x00)).colorimetry)
                .isEqualTo(HdmiRxInfo.P3);
        assertWithMessage("C 0 YCbCr at 576 lines: BT.601")
                .that(HdmiRxInfo.parse(dump(2, "YUV444", "8bit", 0x40, 0x18, 0, 17, 0).replace("VDE: 2160", "VDE: 576")).colorimetry)
                .isEqualTo(HdmiRxInfo.BT601);
        String two = dump(2, "RGB444", "8bit", 0, 0x28, 0x08, 97, 0).replace("Active HDMI Port 2->(0 1 2 3)\n", "")
                + "[ 1.3] ----------------  Mstar HDMI IP0 Info -----------------\n[ 1.3] HDE: 1920\n[ 1.3] VDE: 1080\n";
        assertWithMessage("two inputs with a signal and no active port: nothing, never a guess")
                .that(HdmiRxInfo.parse(two)).isEqualTo(null);
        assertWithMessage("no dump").that(HdmiRxInfo.parse("[ 1.0] nothing here\n")).isEqualTo(null);
        assertWithMessage("null").that(HdmiRxInfo.parse(null)).isEqualTo(null);
        String again = dump(1, "YUV422", "12bit", 0x20, 0xA8, 0, 97, 0) + dump(2, "RGB444", "8bit", 0, 0x28, 0x08, 97, 0);
        assertWithMessage("two dumps in the log: the last one counts").that(HdmiRxInfo.parse(again).port).isEqualTo(2);
    }

    @Test
    void colorSpaceLabel() {
        // the label Auto colour space takes from the receiver where the stock has no label call (Z9X, Z9X HB): the vendor's
        // numbering (1 BT.2020, 2 DCI-P3, 3 BT.709, -1 none) of what the AVI InfoFrame says, never of a default
        HdmiRxInfo bt2020 = HdmiRxInfo.parse(dump(2, "YUV422", "10bit", 0x20, 0xE8, 0x60, 0x61, 0x00));
        assertWithMessage("C 3 EC 6: BT.2020 is label 1").that(bt2020.colorSpaceLabel()).isEqualTo(1);
        HdmiRxInfo cl = HdmiRxInfo.parse(dump(2, "YUV422", "10bit", 0x20, 0xE8, 0x50, 0x61, 0x00));
        assertWithMessage("C 3 EC 5: BT.2020 constant luminance is label 1").that(cl.colorSpaceLabel()).isEqualTo(1);
        HdmiRxInfo y = HdmiRxInfo.parse(dump(1, null, null, 0x40, 0xA8, 0x00, 0x10, 0x40));
        assertWithMessage("C 2: BT.709 is label 3").that(y.colorSpaceLabel()).isEqualTo(3);
        HdmiRxInfo none = HdmiRxInfo.parse(dump(2, "RGB444", "8bit", 0, 0x28, 0x08, 97, 0));
        assertWithMessage("C 0: no data, the 709 shown is the default, never a label")
                .that(none.colorimetryDefault && none.colorSpaceLabel() == -1).isTrue();
        HdmiRxInfo p3 = HdmiRxInfo.parse(dump(2, "RGB444", "8bit", 0, 0xE8, 0x70, 97, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x00));
        assertWithMessage("EC 7 with ACE 0: DCI-P3 is label 2").that(p3.colorSpaceLabel()).isEqualTo(2);
        assertWithMessage("EC 7 without PB14: unknown, no label")
                .that(HdmiRxInfo.parse(dump(2, "RGB444", "8bit", 0, 0xE8, 0x70, 97, 0)).colorSpaceLabel()).isEqualTo(-1);
        assertWithMessage("C 1: an explicit BT.601 is no label")
                .that(HdmiRxInfo.parse(dump(2, "YUV444", "8bit", 0x40, 0x68, 0x00, 17, 0)).colorSpaceLabel()).isEqualTo(-1);
        assertWithMessage("C 3 EC 4: opRGB is no label")
                .that(HdmiRxInfo.parse(dump(2, "RGB444", "8bit", 0, 0xE8, 0x40, 97, 0)).colorSpaceLabel()).isEqualTo(-1);
        assertWithMessage("an empty report is no label").that(new HdmiRxInfo().colorSpaceLabel()).isEqualTo(-1);
    }

    @Test
    void autoColorSpaceRow() {
        // the panel names what the Auto colour space module stands for, like Auto range: "BT.2020 (Auto)"
        Set<SignalItem> items = EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDR, SignalItem.HDMI_FORMAT);
        SignalValues v = new SignalValues();
        v.port = 2; v.width = 3840; v.height = 2160; v.rateCenti = 6000; v.dvi = false; v.hdrType = 1;
        v.rx = HdmiRxInfo.parse(dump(2, "YUV422", "10bit", 0x20, 0xE8, 0x60, 0x61, 0x00));
        v.rx.width = 3840; v.rx.height = 2160;
        SignalText.Words w = SignalTest.MENU;
        String plain = SignalSheet.build(v, items, w).cardRows.toString();
        assertWithMessage("no Auto: the receiver's BT.2020 as before: " + plain).that(plain.contains("r_colorimetry = BT.2020")
                && !plain.contains("color_auto")).isTrue();
        v.autoColorSpace = "bt2020";
        String same = SignalSheet.build(v, items, w).cardRows.toString();
        assertWithMessage("Auto stands for what the source says: \"BT.2020 (Auto)\", no source note: " + same)
                .that(same.contains("r_colorimetry = color_auto|picture.gamut=bt2020") && !same.contains("color_source")).isTrue();
        v.autoColorSpace = "bt709";
        String other = SignalSheet.build(v, items, w).valueRows().toString();
        assertWithMessage("Auto stands for another one than the source says: the source goes into the note: " + other)
                .that(other.contains("r_colorimetry = color_auto|picture.gamut=bt709 (color_source|BT.2020)")).isTrue();
        v.autoColorSpace = "adobe";
        Set<SignalItem> plainItems = EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDR);
        v.rx = null;
        String alone = SignalSheet.build(v, plainItems, w).valueRows().toString();
        assertWithMessage("no receiver and no vendor read: Auto names the row alone: " + alone)
                .that(alone.contains("r_colorimetry = color_auto|picture.gamut=adobe") && !alone.contains("color_source")).isTrue();
        v.autoColorSpace = null;
        assertWithMessage("Auto cleared: no mark")
                .that(SignalSheet.build(v, plainItems, w).valueRows().toString().contains("color_auto")).isFalse();
        v.autoColorSpace = "bt2020";
        v.hdrType = 1;
        assertWithMessage("a model without the menu's colour space words shows nothing of Auto")
                .that(SignalSheet.build(v, plainItems, SignalTest.WORDS).valueRows().toString().contains("color_auto")).isFalse();

        // the source's note goes by what the source says, not by how the row spells it: BT.2020 constant luminance is
        // the BT.2020 Auto stands for
        v.rx = HdmiRxInfo.parse(dump(2, "YUV422", "10bit", 0x20, 0xE8, 0x50, 0x61, 0x00));
        v.rx.width = 3840; v.rx.height = 2160;
        String constLum = SignalSheet.build(v, items, w).valueRows().toString();
        assertWithMessage("the source says BT.2020 CL, Auto stands for BT.2020: no source note: " + constLum)
                .that(constLum.contains("r_colorimetry = color_auto|picture.gamut=bt2020") && !constLum.contains("color_source")).isTrue();
        // a source that sent no colorimetry (the 709 shown is its default): the note keeps both words under Auto
        v.rx = HdmiRxInfo.parse(dump(2, "RGB444", "8bit", 0, 0x28, 0x08, 97, 0));
        v.rx.width = 3840; v.rx.height = 2160;
        String noData = SignalSheet.build(v, items, w).valueRows().toString();
        assertWithMessage("no data from the source: its default and Auto's own colour space both stay in the note: " + noData)
                .that(noData.contains("color_auto|picture.gamut=bt2020 (color_source|BT.709, color_default)")).isTrue();
        // an app's picture (no HDMI input on screen): the panel never says Auto
        v.port = 0;
        SignalSheet app = SignalSheet.build(v, items, w);
        assertWithMessage("no HDMI input: Auto names nothing, neither in the panel nor on the card")
                .that(app.valueRows().toString() + app.cardRows).doesNotContain("color_auto");
    }

    static HdmiRxInfo info(int port, String format, int depth) {
        HdmiRxInfo i = new HdmiRxInfo();
        i.port = port; i.width = 3840; i.height = 2160; i.format = format; i.depth = depth;
        i.colorimetry = HdmiRxInfo.BT709; i.quant = HdmiRxInfo.FULL;
        return i;
    }

    @Test
    void watch() {
        FormatWatch w = new FormatWatch();
        String k = "2:3840x2160p@6000/0";
        assertWithMessage("no signal yet: no request").that(w.due(true, 0)).isEqualTo(0L);
        w.signal(k, 0);
        long id = w.due(true, 0);
        assertWithMessage("panel opened: asks at once").that(id != 0).isTrue();
        assertWithMessage("one request at a time").that(w.due(true, 100)).isEqualTo(0L);
        assertWithMessage("answer shows").that(w.answer(id, info(2, HdmiRxInfo.RGB, 12), 2, 3840, 2160)).isTrue();
        assertWithMessage("shown RGB").that(w.shown().format).isEqualTo(HdmiRxInfo.RGB);
        // the console switches RGB -> YUV 4:2:2 at the same timing: no event, no new key
        assertWithMessage("Normal: not again before 5 s").that(w.due(true, 4_999)).isEqualTo(0L);
        id = w.due(true, 5_000);
        assertWithMessage("Normal: again at 5 s").that(id != 0).isTrue();
        w.answer(id, info(2, HdmiRxInfo.YUV422, 12), 2, 3840, 2160);
        assertWithMessage("format change without a timing change picked up within 5 s")
                .that(w.shown().format).isEqualTo(HdmiRxInfo.YUV422);
        // hidden: never
        FormatWatch hid = new FormatWatch();
        hid.signal(k, 0);
        boolean any = false;
        for (long t = 0; t <= 60_000; t += 100) any |= hid.due(false, t) != 0;
        assertWithMessage("hidden: no request in a minute").that(!any).isTrue();
        // Fast: every second, only while visible
        FormatWatch f = new FormatWatch();
        f.refresh(SignalRefresh.FAST);
        f.signal(k, 0);
        f.answer(f.due(true, 0), info(2, HdmiRxInfo.RGB, 8), 2, 3840, 2160);
        assertWithMessage("Fast: not before 1 s").that(f.due(true, 999)).isEqualTo(0L);
        assertWithMessage("Fast: at 1 s").that(f.due(true, 1_000) != 0).isTrue();
        // stale: a change hides at once, an answer for the old signal is dropped
        FormatWatch s = new FormatWatch();
        s.signal(k, 0);
        s.answer(s.due(true, 0), info(2, HdmiRxInfo.RGB, 12), 2, 3840, 2160);
        long late = s.due(true, 5_000);
        s.signal("2:3840x2160p@6000/1", 5_100);                  // HDR on
        assertWithMessage("a signal change hides the old value at once").that(s.shown()).isEqualTo(null);
        s.answer(late, info(2, HdmiRxInfo.RGB, 12), 2, 3840, 2160);
        assertWithMessage("an answer asked for the old signal is not shown").that(s.shown()).isEqualTo(null);
        assertWithMessage("debounce: not before 1 s of a stable new signal").that(s.due(true, 6_099)).isEqualTo(0L);
        long fresh = s.due(true, 6_100);
        assertWithMessage("debounce: 1 s after the change").that(fresh != 0).isTrue();
        s.answer(fresh, null, 2, 3840, 2160);
        assertWithMessage("a failed read shows nothing").that(s.shown()).isEqualTo(null);
        long p = s.due(true, 11_100);
        s.answer(p, info(0, HdmiRxInfo.RGB, 12), 2, 3840, 2160);
        assertWithMessage("an answer for another port shows nothing").that(s.shown()).isEqualTo(null);
        p = s.due(true, 16_100);
        s.answer(p, info(2, HdmiRxInfo.RGB, 12), -1, 3840, 2160);
        assertWithMessage("an HDMI input missing in the port map shows nothing").that(s.shown()).isEqualTo(null);
        p = s.due(true, 21_100);
        s.answer(p, info(2, HdmiRxInfo.RGB, 12), 2, 1920, 1080);
        assertWithMessage("an answer of another size shows nothing").that(s.shown()).isEqualTo(null);
        p = s.due(true, 26_100);
        s.reset();
        assertWithMessage("closed meanwhile: the late answer is ignored")
                .that(!s.answer(p, info(2, HdmiRxInfo.RGB, 12), 2, 3840, 2160)
                && s.shown() == null).isTrue();
        assertWithMessage("unknown request id ignored")
                .that(!s.answer(12345, info(2, HdmiRxInfo.RGB, 12), 2, 3840, 2160)).isTrue();
        s.signal(null, 30_000);
        assertWithMessage("no input: nothing asked").that(s.due(true, 40_000)).isEqualTo(0L);
        assertWithMessage("Refresh tokens").that(SignalRefresh.of("fast")).isEqualTo(SignalRefresh.FAST);
        assertWithMessage("Refresh default Normal").that(SignalRefresh.of(null)).isEqualTo(SignalRefresh.NORMAL);
        SignalValues v = new SignalValues();
        v.port = 1; v.width = 3840; v.height = 2160; v.rateCenti = 5994; v.hdrType = 1;
        assertWithMessage("key").that(FormatWatch.key(v)).isEqualTo("1:3840x2160p@5994/1");
        v.port = 0;
        assertWithMessage("key: apps on screen").that(FormatWatch.key(v)).isEqualTo(null);
    }

    /**
     * The panel's 500 ms tick as a timeline: the pinned card over HDMI, the console flips its colour format at the same
     * timing, the user switches the input, the panel is hidden. Reads happen only while visible, at the chosen pace.
     */
    @Test
    void timeline() {
        for (SignalRefresh r : SignalRefresh.values()) {
            PanelToggle tg = new PanelToggle();
            FormatWatch w = new FormatWatch();
            w.refresh(r);
            tg.pin(true, true);
            String[] receiver = {HdmiRxInfo.RGB};
            int port = 1, reads = 0, hiddenReads = 0;
            long lastRead = -1, flipSeen = -1, maxGap = 0;
            for (long t = 0; t <= 40_000; t += 500) {
                if (t == 7_000) receiver[0] = HdmiRxInfo.YUV422;          // format change, same timing
                if (t == 15_000) port = 0;                                  // input switch passes through none
                if (t == 16_500) port = 2;
                if (t == 30_000) tg.press();                               // card -> full panel
                if (t == 30_500) tg.press();                               // -> hidden by the user
                PanelMode m = tg.pinTick(port > 0, t);
                if (!m.visible()) w.reset();
                w.signal(port > 0 ? port + ":3840x2160p@6000/0" : null, t);
                long id = w.due(m.visible(), t);
                if (id != 0) {
                    reads++;
                    if (!m.visible()) hiddenReads++;
                    if (lastRead >= 0 && t - lastRead > maxGap && t < 15_000) maxGap = t - lastRead;
                    lastRead = t;
                    w.answer(id, info(port == 1 ? 2 : 0, receiver[0], 12), port == 1 ? 2 : port == 2 ? 0 : -1, 3840, 2160);
                }
                if (flipSeen < 0 && w.shown() != null && HdmiRxInfo.YUV422.equals(w.shown().format)) flipSeen = t;
                if (t == 16_000) assertWithMessage(r + ": pinned card survives the input switch")
                        .that(tg.mode() == PanelMode.COMPACT).isTrue();
                if (t == 16_000) assertWithMessage(r + ": no value while no input").that(w.shown()).isEqualTo(null);
                if (t == 29_500) assertWithMessage(r + ": card still there after the switch")
                        .that(tg.mode() == PanelMode.COMPACT).isTrue();
                if (t == 29_500) assertWithMessage(r + ": HDMI 2 value shown").that(w.shown() != null).isTrue();
                if (t == 35_000) assertWithMessage(r + ": user closed it, it stays closed")
                        .that(tg.mode()).isEqualTo(PanelMode.HIDDEN);
            }
            assertWithMessage(r + ": no read while hidden").that(hiddenReads == 0).isTrue();
            assertWithMessage(r + ": format flip shown within one period (" + (flipSeen - 7_000) + " ms)")
                    .that(flipSeen >= 7_000 && flipSeen - 7_000 <= r.periodMs).isTrue();
            assertWithMessage(r + ": pace " + maxGap + " ms").that(maxGap == r.periodMs).isTrue();
            assertWithMessage(r + ": reads stop after the user closed it").that(lastRead <= 30_500).isTrue();
            assertWithMessage(r + ": some reads").that(reads > 3).isTrue();
        }
    }

    @Test
    void pin() {
        PanelToggle t = new PanelToggle();
        assertWithMessage("pin on over HDMI shows the card").that(t.pin(true, true)).isEqualTo(PanelMode.COMPACT);
        assertWithMessage("a new signal keeps it").that(t.signalChanged(true, true)).isEqualTo(PanelMode.COMPACT);
        assertWithMessage("pin watch keeps it over HDMI").that(t.pinTick(true, 0)).isEqualTo(PanelMode.COMPACT);
        assertWithMessage("input switch: 1.5 s without HDMI keeps it")
                .that(t.pinTick(false, 1_000)).isEqualTo(PanelMode.COMPACT);
        assertWithMessage("  ...").that(t.pinTick(false, 2_500)).isEqualTo(PanelMode.COMPACT);
        assertWithMessage("  the new input").that(t.pinTick(true, 3_000)).isEqualTo(PanelMode.COMPACT);
        t.pinTick(false, 10_000);
        assertWithMessage("back to the apps for 3 s: the pinned card goes")
                .that(t.pinTick(false, 13_000)).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("HDMI again: back").that(t.pinTick(true, 14_000)).isEqualTo(PanelMode.COMPACT);
        assertWithMessage("key: full panel").that(t.press()).isEqualTo(PanelMode.DETAIL);
        assertWithMessage("key: hidden").that(t.press()).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("closed by the user: stays closed over HDMI")
                .that(t.pinTick(true, 15_000)).isEqualTo(PanelMode.HIDDEN);
        t.pinTick(false, 16_000);
        t.pinTick(false, 19_000);
        assertWithMessage("next HDMI input after the apps: shown again")
                .that(t.pinTick(true, 20_000)).isEqualTo(PanelMode.COMPACT);
        t.press();
        assertWithMessage("BACK on the full panel closes it for good too").that(t.back()).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("  stays closed").that(t.pinTick(true, 21_000)).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("option on again shows it").that(t.pin(true, true)).isEqualTo(PanelMode.COMPACT);
        assertWithMessage("standby hides").that(t.hide()).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("after the wake over HDMI it is back")
                .that(t.pinTick(true, 30_000)).isEqualTo(PanelMode.COMPACT);
        assertWithMessage("option off takes it away").that(t.pin(false, true)).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("off: the watch does nothing").that(t.pinTick(true, 31_000)).isEqualTo(PanelMode.HIDDEN);
        PanelToggle apps = new PanelToggle();
        assertWithMessage("pin on over the apps: nothing yet").that(apps.pin(true, false)).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("  then HDMI: the card").that(apps.pinTick(true, 1_000)).isEqualTo(PanelMode.COMPACT);
        PanelToggle own = new PanelToggle();
        own.pin(true, false);
        own.press();                                                         // opened by hand over the apps
        own.pinTick(false, 0);
        assertWithMessage("a card opened by hand over the apps is not taken by the pin")
                .that(own.pinTick(false, 5_000)).isEqualTo(PanelMode.COMPACT);
        PanelToggle pop = new PanelToggle();
        pop.signalChanged(true, true);
        assertWithMessage("unpinned popup still hides after 5 s").that(pop.popupOver()).isEqualTo(PanelMode.HIDDEN);
    }

    static void sheet(String capture) {
        SignalValues v = new SignalValues();
        v.port = 1; v.width = 3840; v.height = 2160; v.rateCenti = 6000; v.interlaced = false; v.dvi = false;
        v.hdrType = 0; v.range = "auto";
        v.rx = HdmiRxInfo.parse(capture);
        Set<SignalItem> items = EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDR, SignalItem.RANGE, SignalItem.HDMI_FORMAT);
        SignalSheet s = SignalSheet.build(v, items, SignalTest.WORDS);
        assertWithMessage("card: the maintainer's order with the receiver's values")
                .that(s.cardRows.toString()).isEqualTo("[r_aspect = 16:9, r_color_format = RGB 4:4:4, "
                + "r_range = range_auto_full, r_colorimetry = BT.709, r_depth = depth_bits|12, r_hdr = hdr_sdr]");
        String full = s.valueRows().toString();
        assertWithMessage("full panel: colorimetry says it is the default")
                .that(full.contains("r_colorimetry = BT.709 (color_default)")).isTrue();
        Set<SignalItem> none = EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDR, SignalItem.RANGE);
        assertWithMessage("model without the bridge: plain rows only")
                .that(SignalSheet.build(v, none, SignalTest.WORDS).cardRows.toString())
                .isEqualTo("[r_aspect = 16:9, r_range = range_auto, r_hdr = hdr_sdr]");
        v.range = "full";
        assertWithMessage("range set by hand: the setting")
                .that(SignalSheet.build(v, items, SignalTest.WORDS).cardRows.toString()
                .contains("r_range = range_full")).isTrue();
        v.range = "auto";
        v.width = 1920; v.height = 1080;
        assertWithMessage("receiver size differs from the HAL's: its rows hidden")
                .that(SignalSheet.build(v, items, SignalTest.WORDS).cardRows.toString())
                .isEqualTo("[r_aspect = 16:9, r_range = range_auto, r_hdr = hdr_sdr]");
        v.width = 3840; v.height = 2160; v.rx = null;
        assertWithMessage("no answer: rows hidden")
                .that(SignalSheet.build(v, items, SignalTest.WORDS).cardRows.toString())
                .isEqualTo("[r_aspect = 16:9, r_range = range_auto, r_hdr = hdr_sdr]");
        v.width = 720; v.height = 576; v.rateCenti = 5000;
        v.rx = HdmiRxInfo.parse(dump(2, "YUV444", "8bit", 0x40, 0x18, 0, 17, 0).replace("HDE: 3840", "HDE: 720")
                .replace("VDE: 2160", "VDE: 576"));
        assertWithMessage("SD: the AVI picture aspect fills the aspect row")
                .that(SignalSheet.build(v, items, SignalTest.WORDS).cardRows.toString()
                .startsWith("[r_aspect = 4:3, r_color_format = YUV 4:4:4")).isTrue();
    }

    @Test
    void ports() {
        String tsv = "item\tcall\tnote\nhdmi_info\tIGmpf 662\tx\nhdmi_format\tMDB HDMIRX bridge ports=1:2,2:0\tnote\n";
        int[] p = SignalItems.ports(tsv);
        assertWithMessage("HDMI 1 = MStar 2").that(SignalItems.port(p, 1)).isEqualTo(2);
        assertWithMessage("HDMI 2 = MStar 0").that(SignalItems.port(p, 2)).isEqualTo(0);
        assertWithMessage("HDMI 3 unknown").that(SignalItems.port(p, 3)).isEqualTo(-1);
        assertWithMessage("apps").that(SignalItems.port(p, 0)).isEqualTo(-1);
        assertWithMessage("no row: unknown")
                .that(SignalItems.port(SignalItems.ports("hdmi_info\tx\n"), 1)).isEqualTo(-1);
        Set<SignalItem> m = SignalItems.parse(tsv);
        assertWithMessage("the bridge item parses").that(m.contains(SignalItem.HDMI_FORMAT)).isTrue();
        assertWithMessage("shown without the reader naming it")
                .that(SignalItems.shown(m, EnumSet.of(SignalItem.HDMI_INFO))
                .contains(SignalItem.HDMI_FORMAT)).isTrue();
        assertWithMessage("not shown where the model lacks it")
                .that(!SignalItems.shown(EnumSet.of(SignalItem.HDMI_INFO),
                EnumSet.allOf(SignalItem.class)).contains(SignalItem.HDMI_FORMAT)).isTrue();
        assertWithMessage("never counted by the HAL budget").that(new SignalBudget(EnumSet.of(SignalItem.HDMI_FORMAT))
                .due(0, PanelMode.DETAIL, true).isEmpty()).isTrue();
    }
}
