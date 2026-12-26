// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The size and the gain of the Dolby Vision screen, which one call takes together. */
final class DolbyScreenTest {
    private static final class Vendor implements DolbyScreen.Port {
        final List<String> sent = new ArrayList<>();
        int size = 120, gain = 12;
        boolean takes = true;

        @Override public int dvSize() { return size; }

        @Override public int dvGain() { return gain; }

        @Override public boolean dvSet(int newGain, int newSize) {
            sent.add(newGain + " " + newSize);
            if (takes) {
                gain = newGain;
                size = newSize;
            }
            return takes;
        }
    }

    private final Vendor vendor = new Vendor();

    @Test
    void theOtherValueGoesOutAsItIs() throws Exception {
        assertThat(DolbyScreen.size(vendor, 300)).isEqualTo(300);
        assertThat(DolbyScreen.gain(vendor, 5)).isEqualTo(5);
        assertThat(DolbyScreen.again(vendor)).isTrue();
        assertThat(vendor.sent).containsExactly("12 300", "5 300", "5 300").inOrder();
    }

    /** As the stock: what cannot be read goes out as 100 inches with the gain 1.0. */
    @Test
    void aValueThatNoListHasGoesOutAsTheUsualOne() throws Exception {
        vendor.gain = 0;
        DolbyScreen.size(vendor, 80);
        vendor.size = -1;
        DolbyScreen.gain(vendor, 20);
        vendor.size = vendor.gain = 77;
        DolbyScreen.again(vendor);
        assertThat(vendor.sent).containsExactly("10 80", "20 100", "10 100").inOrder();
    }

    @Test
    void theAnswerIsWhatTheVendorHasAfterwards() throws Exception {
        vendor.takes = false;
        assertThat(DolbyScreen.size(vendor, 200)).isEqualTo(120);
        assertThat(DolbyScreen.gain(vendor, 20)).isEqualTo(12);
        assertThat(DolbyScreen.again(vendor)).isFalse();
    }

    @Test
    void onlyTheListsOfTheStockGoOut() {
        List<Integer> sizes = new ArrayList<>(), gains = new ArrayList<>();
        for (int v = -5; v <= 400; v++) {
            if (DolbyScreen.isSize(v)) sizes.add(v);
            if (DolbyScreen.isGain(v)) gains.add(v);
        }
        assertThat(sizes).containsExactly(80, 88, 90, 100, 110, 120, 130, 140, 150, 160, 170, 180, 190, 200, 250, 300).inOrder();
        assertThat(gains).containsExactly(5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20).inOrder();
        assertThrows(IllegalArgumentException.class, () -> DolbyScreen.size(vendor, 85));
        assertThrows(IllegalArgumentException.class, () -> DolbyScreen.gain(vendor, 21));
        assertThat(vendor.sent).isEmpty();
    }

    @Test
    void onlyWhileDolbyVisionPlays() {
        for (int hdr = -1; hdr <= 6; hdr++) assertThat(DolbyScreen.shown(hdr)).isEqualTo(hdr == 2);
    }
}
