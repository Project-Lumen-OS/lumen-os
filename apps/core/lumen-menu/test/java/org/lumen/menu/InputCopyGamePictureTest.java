// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

/**
 * Same settings on all inputs while the game picture is on screen: only a projector whose vendor keeps user values of its
 * game picture (its profile has Copy into Game) shares them. Elsewhere the menu names the picture and stores nothing for it.
 */
public final class InputCopyGamePictureTest {
    private static final String SAME = "inputs 1\nsame\n";

    private String stored = SAME;

    private InputCopy copy(boolean keepsGameValues) {
        MenuProfile p = MenuProfile.parse("{\"schema\": 1, \"device\": \"test\", \"model\": \"T0001\","
                + "\"features\": {\"picture.mode\": {\"options\": [\"standard\"]}, \"picture.memc\": {\"options\": [\"off\", \"low\"]},"
                + "\"picture.inputs\": {}, \"picture.inputs.same\": {}" + (keepsGameValues ? ", \"picture.inputs.game\": {}" : "") + "},"
                + "\"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}");
        return new InputCopy(null, p, onMain -> onMain.accept(1), new InputCopy.Store() {
            @Override public String load() { return stored; }

            @Override public void save(String text, Consumer<Boolean> kept) {
                stored = text;
                kept.accept(true);
            }
        });
    }

    private static MenuState game() {
        return MenuState.builder().put(FeatureId.PICTURE_MODE, PictureNow.GAME).put(FeatureId.PICTURE_MEMC, "low").format(HdrFormat.SDR).build();
    }

    @Test
    public void whereTheVendorKeepsNoValuesNothingIsStoredForIt() {
        InputCopy c = copy(false);
        assertThat(c.key(game())).isNull();
        assertThat(c.canUndo(game())).isFalse();
        c.afterWrite(FeatureId.PICTURE_MEMC, game());
        assertWithMessage("the switch stays on, no entry for the game picture").that(stored).isEqualTo(SAME);
    }

    @Test
    public void whereItKeepsThemTheGamePictureHasAKeyOfItsOwn() {
        assertThat(copy(true).key(game())).isEqualTo("game|SDR");
    }

    @Test
    public void everyOtherModeHasItsKeyOnBoth() {
        MenuState standard = MenuState.builder().put(FeatureId.PICTURE_MODE, "standard").format(HdrFormat.SDR).build();
        assertThat(copy(false).key(standard)).isEqualTo("standard|SDR");
        assertThat(copy(true).key(standard)).isEqualTo("standard|SDR");
        assertThat(copy(false).key(null)).isNull();
    }
}
