// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmiports;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;
import org.lumen.hdmiports.GameDevice.Brand;

/** Which HDMI-CEC device is a game console. */
public final class GameDeviceTest {
    private static final int UNKNOWN = 0xFFFFFF, SONY = GameDevice.VENDOR_SONY, MICROSOFT = 0x0050F2, NINTENDO = 0x0009BF;

    private static Brand named(String name) { return GameDevice.brand(name, UNKNOWN, true); }

    @Test
    void theStockListAnywhereInTheNameInAnyCase() {
        assertThat(named("PlayStation 5")).isEqualTo(Brand.PLAYSTATION);
        assertThat(named("XBOX ONE")).isEqualTo(Brand.XBOX);
        assertThat(named("Switch 2")).isEqualTo(Brand.NINTENDO);
        assertThat(named("My switch")).isEqualTo(Brand.NINTENDO);
        assertThat(named(" steam deck ")).isEqualTo(Brand.STEAM_DECK);
    }

    @Test
    void theNamesLumenAdds() {
        assertThat(named("PS5")).isEqualTo(Brand.PLAYSTATION);
        assertThat(named("Sony PS4 Pro")).isEqualTo(Brand.PLAYSTATION);
        assertThat(named("NintendoSwitch")).isEqualTo(Brand.NINTENDO);
        assertWithMessage("only as a word").that(named("XPS5000")).isNull();
        assertThat(named("PS1")).isNull();
    }

    @Test
    void aNameSpeaksBeforeTheVendor() {
        assertWithMessage("a Blu-ray player of Sony").that(GameDevice.brand("BDP-S6700", SONY, true)).isNull();
        assertThat(GameDevice.brand("Surface Hub", MICROSOFT, true)).isNull();
        assertThat(GameDevice.brand("PlayStation 5", SONY, false)).isEqualTo(Brand.PLAYSTATION);
    }

    @Test
    void theVendorSpeaksForADeviceWithoutAName() {
        for (String none : new String[] {null, "", "  ", "Playback_1", "playback 2"}) {
            assertThat(GameDevice.brand(none, SONY, true)).isEqualTo(Brand.PLAYSTATION);
            assertWithMessage("a Sony receiver or recorder").that(GameDevice.brand(none, SONY, false)).isNull();
            assertThat(GameDevice.brand(none, MICROSOFT, true)).isEqualTo(Brand.XBOX);
            assertThat(GameDevice.brand(none, NINTENDO, true)).isEqualTo(Brand.NINTENDO);
            assertThat(GameDevice.brand(none, UNKNOWN, true)).isNull();
        }
    }

    @Test
    void theFrameworksNamesAreNoNames() {
        for (String s : new String[] {"Playback_1", " Recorder_2 ", "Tuner_1", "TV", "Audio", "AudioSystem", "Audio System", "Playback 1", "", null}) {
            assertThat(GameDevice.realName(s)).isNull();
        }
        assertThat(GameDevice.realName(" PlayStation 5 ")).isEqualTo("PlayStation 5");
        assertThat(GameDevice.realName("Playback")).isEqualTo("Playback");
    }
}
