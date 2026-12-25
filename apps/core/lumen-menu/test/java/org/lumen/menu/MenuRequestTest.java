// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** The places other apps ask for (MenuRequest): the names of the first quick panel are translated, nothing else is lost. */
public final class MenuRequestTest {
    private static String home(String section) { return MenuRequest.place(MenuRequest.SHOW_PANEL, section); }

    @Test
    public void theOldNamesAreThePagesTheyMeant() {
        assertThat(home("projection")).isEqualTo(MenuSpec.KEYSTONE);
        assertThat(home("projection_mode")).isEqualTo(MenuSpec.PROJECTION);
        assertThat(home("hdmi")).isEqualTo(MenuSpec.GAME);
    }

    /** Everything that MenuController.show knows comes through as it is: the menu alone decides what it has. */
    @Test
    public void everyOtherPlaceGoesOnAsItIs() {
        for (String place : new String[] {MenuSpec.KEYSTONE, MenuSpec.FOCUS, MenuSpec.PICTURE, MenuSpec.SOUND, MenuSpec.GAME,
                MenuSpec.EYE, MenuSpec.GENERAL, MenuSpec.LAMP, MenuSpec.NETWORK, MenuSpec.SOURCE, MenuSpec.DEVELOPER,
                MenuRequest.STOCK_SYSTEM, FeatureId.SETTINGS_HDMI.id, FeatureId.SETTINGS_PARENTAL.id, FeatureId.PICTURE_3D.id,
                MenuRequest.PRO_PAGE, MenuRequest.GAME_MENU_PLACE, MenuRequest.PAGE + MenuSpec.PICTURE,
                MenuRequest.ROW + FeatureId.PICTURE_IRIS.id, MenuRequest.ROW_PAGE + FeatureId.PICTURE_DV_SCREEN.id,
                MenuRequest.PIN_QUICK + "org.example.module/row", MenuRequest.PIN_KEYS + "org.example.module/row", "manual_keystone", "input"}) {
            assertThat(home(place)).isEqualTo(place);
            assertThat(home(MenuRequest.key(place))).isEqualTo(MenuRequest.key(place));
        }
    }

    @Test
    public void theMarkOfAKeyStaysOnATranslatedName() {
        assertThat(home(MenuRequest.key("projection"))).isEqualTo(MenuRequest.key(MenuSpec.KEYSTONE));
        assertThat(home(MenuRequest.KEY)).isNull();
    }

    @Test
    public void noNameIsTheCard() {
        assertThat(home(null)).isNull();
        assertThat(home("")).isNull();
    }

    /** The key says where to go, a section in the same request does not change it. */
    @Test
    public void theActionOfAKeyOpensItsOwnPlace() {
        assertThat(MenuRequest.place(MenuRequest.PICTURE_PRO, "hdmi")).isEqualTo(MenuRequest.key(MenuRequest.PRO_PAGE));
        assertThat(MenuRequest.place(MenuRequest.GAME_MODE, null)).isEqualTo(MenuRequest.key(MenuSpec.GAME));
        assertThat(MenuRequest.place(MenuRequest.GAME_MENU, null)).isEqualTo(MenuRequest.key(MenuRequest.GAME_MENU_PLACE));
        assertThat(MenuRequest.place(MenuRequest.BRIGHTNESS, null)).isEqualTo(MenuRequest.key(MenuSpec.LAMP));
    }
}
