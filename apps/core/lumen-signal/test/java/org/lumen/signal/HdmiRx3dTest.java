// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

/**
 * The receiver's 3D facts for Lumen Core's capability stereo (HdmiRxInfo.interlaced and structure): the Vendor Specific
 * InfoFrame's 3D_Structure from a printed VS packet whose checksum adds up (HDMI 1.4b and HDMI Forum), nothing from a
 * 2D packet, a broken one or none. Dumps in the Z9X print layout (header, pad, PB0 ..; proven by the PS5 capture), with
 * real checksums; the real PS5 capture carries no 3D.
 */
public final class HdmiRx3dTest {
    private static final int HDMI14 = 0x000C03, FORUM = 0xC45DD8;

    /** A dump of one receiver with an active signal and the VS packet {@code pb} (PB1..; PB0 is computed). */
    static String dump(int width, int height, int interlace, int len, int... pb) {
        return dump(1, width, height, interlace, len, pb);
    }

    static String dump(int version, int width, int height, int interlace, int len, int... pb) {
        StringBuilder b = new StringBuilder();
        b.append("---- Mstar HDMI IP0 Info\n").append("HDE: ").append(width).append('\n').append("VDE: ").append(height)
                .append('\n').append("Interlace mode: ").append(interlace).append('\n').append("Color space RGB444\n");
        if (len > 0) {
            int sum = 0x81 + version + len;
            for (int k = 0; k < len; k++) sum += k < pb.length ? pb[k] : 0;
            int[] bytes = new int[4 + 1 + len];
            bytes[0] = 0x81;
            bytes[1] = version;
            bytes[2] = len;
            bytes[3] = 0;                                         // the pad byte of the Z9X print
            bytes[4] = (0x100 - (sum & 0xFF)) & 0xFF;             // PB0, the checksum
            for (int k = 0; k < len; k++) bytes[5 + k] = k < pb.length ? pb[k] : 0;
            for (int k = 0; k < bytes.length; k++) b.append(String.format("VS packet Byte %d: 0x%02x%n", k, bytes[k]));
        }
        return b.toString();
    }

    static int[] oui(int oui, int... rest) {
        int[] pb = new int[3 + rest.length];
        pb[0] = oui & 0xFF;
        pb[1] = (oui >> 8) & 0xFF;
        pb[2] = (oui >> 16) & 0xFF;
        System.arraycopy(rest, 0, pb, 3, rest.length);
        return pb;
    }

    @Test
    void framePackingAnnounced() {
        HdmiRxInfo i = HdmiRxInfo.parse(dump(1920, 2205, 0, 5, oui(HDMI14, 0x40, 0x00)));
        assertThat(i.structure).isEqualTo(0);
        assertThat(i.width).isEqualTo(1920);
        assertThat(i.height).isEqualTo(2205);
        assertThat(i.interlaced).isFalse();
    }

    @Test
    void topAndBottomAnnounced() {
        assertThat(HdmiRxInfo.parse(dump(1920, 1080, 0, 5, oui(HDMI14, 0x40, 0x60))).structure).isEqualTo(6);
    }

    @Test
    void sideBySideHalfAnnounced() {
        assertThat(HdmiRxInfo.parse(dump(1920, 1080, 0, 6, oui(HDMI14, 0x40, 0x80, 0x00))).structure).isEqualTo(8);
    }

    @Test
    void hdmiForumThreeDValid() {
        assertThat(HdmiRxInfo.parse(dump(1920, 1080, 0, 7, oui(FORUM, 0x01, 0x01, 0x60, 0x00))).structure).isEqualTo(6);
        assertWithMessage("3D_Valid clear: no 3D, ALLM alone")
                .that(HdmiRxInfo.parse(dump(1920, 1080, 0, 7, oui(FORUM, 0x01, 0x02, 0x60, 0x00))).structure)
                .isEqualTo(HdmiRxInfo.NO_3D);
    }

    @Test
    void hdmiForumShortestThreeDPacket() {
        assertThat(HdmiRxInfo.parse(dump(1920, 2205, 0, 6, oui(FORUM, 0x01, 0x01, 0x00))).structure).isEqualTo(0);
        assertWithMessage("no PB6: no 3D_F_Structure")
                .that(HdmiRxInfo.parse(dump(1920, 1080, 0, 5, oui(FORUM, 0x01, 0x01))).structure).isEqualTo(HdmiRxInfo.NO_3D);
    }

    @Test
    void theLongestPacketCounts() {
        assertThat(HdmiRxInfo.parse(dump(1920, 1080, 0, 27, oui(HDMI14, 0x40, 0x60))).structure).isEqualTo(6);
    }

    @Test
    void anyVersionCounts() {
        assertThat(HdmiRxInfo.parse(dump(0, 1920, 1080, 0, 5, oui(HDMI14, 0x40, 0x60))).structure).isEqualTo(6);
    }

    @Test
    void tooShortForThreeD() {
        assertThat(HdmiRxInfo.parse(dump(1920, 1080, 0, 4, oui(HDMI14, 0x40))).structure).isEqualTo(HdmiRxInfo.NO_3D);
    }

    /** The other print order (16-bit words from header byte 1, high byte first), as a receiver prints its HDR packet. */
    @Test
    void swappedPrintCounts() {
        int len = 5;
        int[] pb = oui(HDMI14, 0x40, 0x60);
        int sum = 0x81 + 1 + len;
        for (int v : pb) sum += v;
        int[] packet = new int[2 + 1 + len];                       // version, length, PB0..PB5
        packet[0] = 1;
        packet[1] = len;
        packet[2] = (0x100 - (sum & 0xFF)) & 0xFF;
        System.arraycopy(pb, 0, packet, 3, pb.length);
        int[] printed = new int[packet.length + 1];
        for (int k = 0; k < packet.length; k++) printed[k ^ 1] = packet[k];
        StringBuilder b = new StringBuilder("---- Mstar HDMI IP0 Info\nHDE: 1920\nVDE: 1080\nColor space RGB444\n");
        for (int k = 0; k < printed.length; k++) b.append(String.format("VS packet Byte %d: 0x%02x%n", k, printed[k] & 0xFF));
        assertThat(HdmiRxInfo.parse(b.toString()).structure).isEqualTo(6);
    }

    @Test
    void aPacketWithoutItsVersionByteIsNoPacket() {
        String d = dump(1920, 1080, 0, 5, oui(HDMI14, 0x40, 0x60));
        assertThat(HdmiRxInfo.parse(d).structure).isEqualTo(6);
        String noVersion = d.replace(String.format("VS packet Byte 1: 0x01%n"), "");
        assertThat(noVersion).isNotEqualTo(d);
        assertThat(HdmiRxInfo.parse(noVersion).structure).isEqualTo(HdmiRxInfo.NO_3D);
    }

    @Test
    void extendedResolutionIsNotThreeD() {
        assertThat(HdmiRxInfo.parse(dump(3840, 2160, 0, 5, oui(HDMI14, 0x20, 0x01))).structure).isEqualTo(HdmiRxInfo.NO_3D);
    }

    @Test
    void brokenChecksumSwitchesNothing() {
        String d = dump(1920, 1080, 0, 5, oui(HDMI14, 0x40, 0x60)).replace("VS packet Byte 9: 0x60", "VS packet Byte 9: 0x61");
        assertThat(HdmiRxInfo.parse(d).structure).isEqualTo(HdmiRxInfo.NO_3D);
    }

    @Test
    void missingBytesSwitchNothing() {
        String d = dump(1920, 1080, 0, 5, oui(HDMI14, 0x40, 0x60)).replace("VS packet Byte 9: 0x60\n", "");
        assertThat(HdmiRxInfo.parse(d).structure).isEqualTo(HdmiRxInfo.NO_3D);
    }

    @Test
    void noPacketNoThreeD() {
        HdmiRxInfo i = HdmiRxInfo.parse(dump(1920, 1080, 1, 0));
        assertThat(i.structure).isEqualTo(HdmiRxInfo.NO_3D);
        assertThat(i.interlaced).isTrue();
    }

    @Test
    void foreignOuiIsNotThreeD() {
        assertThat(HdmiRxInfo.parse(dump(1920, 1080, 0, 5, oui(0x00D046, 0x40, 0x60))).structure).isEqualTo(HdmiRxInfo.NO_3D);
    }

    /** The real PS5 capture: an HDMI Forum VSIF (ALLM, its checksum adds up) without 3D. */
    @Test
    void realCaptureCarriesNoThreeD() throws Exception {
        String f = System.getProperty("fixture");
        HdmiRxInfo i = HdmiRxInfo.parse(new String(Files.readAllBytes(Paths.get(f)), StandardCharsets.UTF_8));
        assertThat(i).isNotNull();
        assertThat(i.structure).isEqualTo(HdmiRxInfo.NO_3D);
        assertThat(i.interlaced).isFalse();
    }
}
