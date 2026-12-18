// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Over the projector's apps the card must never offer the Android display mode as the signal itself (2026-12-18,
 * Flagship Live beta7: the card said "Projector apps" and a big 60 Hz while a 23.976 fps film played; the 60 is the
 * Android screen, not the film). The one regression of an earlier change that runs against the code before the
 * change too: it uses only the sheet and the values every earlier build has.
 */
public final class AppsCardTest {
    /** A model that reads no video rate: the input, the HDR kind, the chip rate and the Android screen. */
    private static Set<SignalItem> plainModel() {
        return EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDR, SignalItem.CHIP_RATE, SignalItem.SCREEN);
    }

    @Test
    void appsCardNamesTheAndroidScreenAndOffersNoBigRate() {
        SignalValues v = SignalTest.full();
        v.port = 0;                                    // the apps are on screen: Android runs at 60 Hz
        v.screenWidth = 1920; v.screenHeight = 1080; v.screenRateCenti = 6000;
        SignalSheet s = SignalSheet.build(v, plainModel(), SignalTest.WORDS);
        assertWithMessage("the apps card has no big mode line: that 60 Hz is the Android screen, not the content")
                .that(s.big).isNull();
        assertWithMessage("the apps card names the Android screen as its own labelled line")
                .that(s.cardRows.toString()).isEqualTo("[r_screen = 1920\u00d71080 @ hz|60]");
    }
}
