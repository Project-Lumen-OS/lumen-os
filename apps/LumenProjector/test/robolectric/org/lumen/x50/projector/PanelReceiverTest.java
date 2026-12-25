// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Where a menu request leads on the MT9681 family: the places of every projector, and Home's tiles that are no page. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class PanelReceiverTest {
    private static String home(String action, String section) { return PanelReceiver.place(MenuRequest.SHOW_PANEL, action, section); }

    @Test
    public void aSectionIsAPlaceOfTheMenu() {
        assertThat(home(null, "picture")).isEqualTo(MenuSpec.PICTURE);
        assertThat(home("", "projection")).isEqualTo(MenuSpec.KEYSTONE);
        assertThat(home(null, MenuRequest.XGIMI_SYSTEM)).isEqualTo(MenuRequest.XGIMI_SYSTEM);
        assertThat(home(null, MenuRequest.PIN_QUICK + "org.example.module/row")).isEqualTo(MenuRequest.PIN_QUICK + "org.example.module/row");
        assertThat(home(null, null)).isNull();
    }

    /** The corners open from the Keystone page here: their request opens that page. */
    @Test
    public void theCornersAreOnTheKeystonePage() {
        assertThat(home(null, "manual_keystone")).isEqualTo(MenuSpec.KEYSTONE);
    }

    @Test
    public void theSleepTimerIsInAllSettingsAndAnUnknownTileIsTheCard() {
        assertThat(home("sleep_timer", null)).isEqualTo(MenuSpec.GENERAL);
        assertThat(home("reboot", "eye")).isNull();
    }

    @Test
    public void aKeyOfTheRemoteKeepsItsMark() {
        assertThat(PanelReceiver.place(MenuRequest.IRIS, null, null)).isEqualTo(MenuRequest.key(MenuRequest.ROW + "picture.iris"));
    }
}
