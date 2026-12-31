// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Over the projector's apps the card must never offer the Android display mode as the signal itself (2026-12-18,
 * Flagship Live beta7: the card said "Projector apps" and a big 60 Hz while a 23.976 fps film played; the 60 is the
 * Android screen, not the film. 2026-12-31, beta35: its 1920x1080 stood alone on the card, and testers with 4K files
 * reported that Lumen OS plays them in Full HD).
 */
public final class AppsCardTest {
    /** A model that reads nothing of a film: the input, the HDR kind, the chip rate and the Android screen. */
    private static Set<SignalItem> plainModel() {
        return EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDR, SignalItem.CHIP_RATE, SignalItem.SCREEN);
    }

    @Test
    void whereNoFilmCanBeReadOnlyTheFullPanelNamesTheAndroidScreen() {
        Shown v = SignalTest.full();
        v.port = 0;                                    // the apps are on screen: Android runs at 60 Hz
        v.screenWidth = 1920; v.screenHeight = 1080; v.screenRate = Rate.centi(6000, 0);
        SignalSheet s = v.sheet(plainModel(), SignalTest.WORDS);
        assertWithMessage("the apps card has no big mode line: that 60 Hz is the Android screen, not the content")
                .that(s.big).isNull();
        assertWithMessage("a size alone on the card reads as the size of the film").that(s.cardRows).isEmpty();
        assertWithMessage("the card still says what is on screen").that(s.port).isEqualTo("port_apps");
        assertWithMessage("the full panel names the Android screen as its own labelled line")
                .that(s.valueRows().toString()).contains("r_screen = 1920\u00d71080 @ hz|60");
    }

    @Test
    void aFilmStandsBesideTheAndroidScreen() {
        Shown v = SignalTest.full();
        v.port = 0;
        v.videoWidth = 3840; v.videoHeight = 2176; v.videoRate = Rate.milli(23976);
        Set<SignalItem> items = plainModel();
        items.add(SignalItem.VIDEO);
        assertThat(v.sheet(items, SignalTest.WORDS).cardRows.toString())
                .isEqualTo("[r_video = 3840\u00d72160 @ fps|23,976, r_screen = 1920\u00d71080 @ hz|60]");
        v.videoRate = Rate.NONE;
        assertWithMessage("a rate that nobody trusts is left out").that(v.sheet(items, SignalTest.WORDS).cardRows.toString())
                .startsWith("[r_video = 3840\u00d72160, ");
        v.videoWidth = v.videoHeight = 0;
        assertWithMessage("no film").that(v.sheet(items, SignalTest.WORDS).cardRows.toString()).startsWith("[r_video = unknown, ");
    }
}
