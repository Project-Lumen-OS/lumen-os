// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The size and the gain of the screen of HDR, which one struct takes together. */
final class HdrScreenTest {
    private static final int SPORT = 9, IMAX = 2;

    private static final class Vendor implements HdrScreen.Port {
        final List<String> sent = new ArrayList<>();
        int[] now = {12, 120};
        boolean takes = true;

        @Override public int[] screen() { return now == null ? null : now.clone(); }

        @Override public int screenSet(int gain, int size) {
            sent.add(gain + " " + size);
            if (takes) now = new int[] {gain, size};
            return 0;
        }
    }

    private final Vendor vendor = new Vendor();
    private final HdrScreen screen = new HdrScreen(80, 135, 200);

    @Test
    void theOtherValueGoesOutAsItIs() throws Exception {
        assertThat(screen.size(vendor, 300)).isEqualTo(300);
        assertThat(screen.gain(vendor, 5)).isEqualTo(5);
        assertThat(screen.again(vendor)).isTrue();
        assertThat(vendor.sent).containsExactly("12 300", "5 300", "5 300").inOrder();
    }

    @Test
    void theAnswerIsWhatTheVendorHasAfterwards() throws Exception {
        vendor.takes = false;
        assertThat(screen.size(vendor, 200)).isEqualTo(120);
        assertThat(screen.gain(vendor, 20)).isEqualTo(12);
    }

    @Test
    void withoutTheOtherValueNothingIsSent() throws Exception {
        for (int[] none : new int[][] {null, {0, 0}, {21, 85}}) {
            vendor.now = none;
            assertThat(screen.size(vendor, 100)).isEqualTo(HdrScreen.UNREAD);
            assertThat(screen.gain(vendor, 10)).isEqualTo(HdrScreen.UNREAD);
            assertThat(screen.again(vendor)).isFalse();
        }
        assertThat(vendor.sent).isEmpty();
    }

    @Test
    void imaxHasSizesOfItsOwnAndNoGain() {
        assertThat(screen.sizes(IMAX)).asList().containsExactly(80, 135, 200).inOrder();
        assertThat(screen.sizes(SPORT)).asList().containsExactly(80, 90, 100, 110, 120, 130, 140, 150, 160, 170, 180, 190, 200, 250, 300).inOrder();
        assertThat(screen.isSize(135)).isTrue();
        assertThat(new HdrScreen(80, 120, 150).isSize(135)).isFalse();
        assertThat(HdrScreen.gainAllowed(IMAX)).isFalse();
        assertThat(HdrScreen.gainAllowed(SPORT)).isTrue();
        assertThrows(IllegalArgumentException.class, () -> screen.size(vendor, 85));
        assertThrows(IllegalArgumentException.class, () -> screen.gain(vendor, 4));
    }

    /** SDR, HDR10, Dolby Vision, an unnamed one, HLG, HDR10+, HDR Vivid. */
    @Test
    void itIsThereForHdrWithoutDolbyVision() {
        for (int hdr = -1; hdr <= 6; hdr++) {
            assertThat(HdrScreen.shown(hdr, true)).isEqualTo(hdr == 1 || hdr >= 3);
            assertThat(HdrScreen.shown(hdr, false)).isEqualTo(hdr == 1 || hdr == 3 || hdr >= 5);
        }
    }
}
