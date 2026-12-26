// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.audio;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** The vendor's audio events 1 and 6 become the stock audio HAL keys of XgimiServices.registerAudioEvent, every other one stays with its owner. */
final class VendorAudioEventsTest {
    @Test
    void theStockAudioHalKeys() {
        assertWithMessage("event 1 = the source change key")
                .that(VendorAudioEvents.keyFor(1, "2")).isEqualTo("xgimi_audio_source_change=2");
        assertWithMessage("event 1 value 0")
                .that(VendorAudioEvents.keyFor(1, "0")).isEqualTo("xgimi_audio_source_change=0");
        assertWithMessage("event 6 = the EQ change key")
                .that(VendorAudioEvents.keyFor(6, "3")).isEqualTo("xgimi_audio_EQ_change=3");
        assertWithMessage("event 6 negative value")
                .that(VendorAudioEvents.keyFor(6, "-1")).isEqualTo("xgimi_audio_EQ_change=-1");
        for (int t : new int[] {0, 2, 3, 4, 5, 7, 8, 9, 10, 11, 12, 13, 14}) {
            assertWithMessage("event " + t + " not passed on").that(VendorAudioEvents.keyFor(t, "1")).isEqualTo(null);
        }
        assertWithMessage("empty value (stock TextUtils.isEmpty)")
                .that(VendorAudioEvents.keyFor(1, "")).isEqualTo(null);
        assertWithMessage("null value").that(VendorAudioEvents.keyFor(6, null)).isEqualTo(null);
        assertWithMessage("bad value (stock parseInt throws)").that(VendorAudioEvents.keyFor(1, "x")).isEqualTo(null);
        assertWithMessage("value with space").that(VendorAudioEvents.keyFor(6, " 1")).isEqualTo(null);
    }
}
