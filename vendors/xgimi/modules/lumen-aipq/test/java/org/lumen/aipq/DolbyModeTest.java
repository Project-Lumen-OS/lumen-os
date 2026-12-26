// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The bright and the dark picture mode of Dolby Vision. */
final class DolbyModeTest {
    private static final class Vendor implements DolbyMode.Port {
        final List<Integer> sent = new ArrayList<>();
        int mode;
        boolean takes = true;

        @Override public int dvMode() { return mode; }

        @Override public boolean dvModeSet(int to) {
            sent.add(to);
            if (takes) mode = to;
            return false;                                   // what it answers counts for nothing, as on the stock
        }
    }

    private final Vendor vendor = new Vendor();

    @Test
    void eachHasItsNumber() {
        assertThat(DolbyMode.token(0)).isEqualTo("dv_bright");
        assertThat(DolbyMode.token(1)).isEqualTo("dv_dark");
        for (int other : new int[] {-1, 2}) assertThat(DolbyMode.token(other)).isNull();
        assertThat(DolbyMode.mode("dv_bright")).isEqualTo(0);
        assertThat(DolbyMode.mode("dv_dark")).isEqualTo(1);
        assertThat(DolbyMode.mode("sport")).isEqualTo(-1);
        assertThat(DolbyMode.mode(null)).isEqualTo(-1);
    }

    @Test
    void itIsDoneWhenTheVendorHasIt() throws Exception {
        assertThat(DolbyMode.set(vendor, 1)).isTrue();
        assertThat(DolbyMode.set(vendor, 0)).isTrue();
        vendor.takes = false;
        assertThat(DolbyMode.set(vendor, 1)).isFalse();
        assertThat(vendor.sent).containsExactly(1, 0, 1).inOrder();
    }

    @Test
    void noOtherNumberGoesOut() {
        for (int other : new int[] {-1, 2}) assertThrows(IllegalArgumentException.class, () -> DolbyMode.set(vendor, other));
        assertThat(vendor.sent).isEmpty();
    }
}
