// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;
import android.provider.Settings;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** The row Colour vision over the colour correction of Android: the filters of the stock and their modes. */
@RunWith(RobolectricTestRunner.class)
public final class ColourVisionTest {
    private static final String ON = "accessibility_display_daltonizer_enabled", MODE = "accessibility_display_daltonizer";
    private final Context app = RuntimeEnvironment.getApplication();

    private int stored(String key) { return Settings.Secure.getInt(app.getContentResolver(), key, -7); }

    @Test public void everyFilterOfTheStock() {
        assertWithMessage("nothing stored").that(ColourVision.get(app)).isEqualTo("off");
        assertThat(ColourVision.TOKENS).asList().containsExactly("gray", "red_green", "green_red", "blue_yellow").inOrder();
        int[] modes = {0, 11, 12, 13};
        for (int i = 0; i < modes.length; i++) {
            String token = ColourVision.TOKENS[i];
            assertThat(ColourVision.set(app, token)).isTrue();
            assertWithMessage(token).that(stored(MODE)).isEqualTo(modes[i]);
            assertWithMessage(token).that(stored(ON)).isEqualTo(1);
            assertThat(ColourVision.get(app)).isEqualTo(token);
        }
    }

    @Test public void offKeepsTheFilterAndAnUnknownWordWritesNothing() {
        ColourVision.set(app, "blue_yellow");
        assertThat(ColourVision.set(app, "off")).isTrue();
        assertThat(ColourVision.get(app)).isEqualTo("off");
        assertThat(ColourVision.set(app, "sepia")).isFalse();
        assertThat(stored(ON)).isEqualTo(0);
        assertThat(stored(MODE)).isEqualTo(13);
    }

    @Test public void whatAnotherAppHasStored() {
        Settings.Secure.putInt(app.getContentResolver(), ON, 1);
        assertWithMessage("on without a mode is the default of Android").that(ColourVision.get(app)).isEqualTo("green_red");
        Settings.Secure.putInt(app.getContentResolver(), MODE, 7);
        assertWithMessage("a mode that the stock has not").that(ColourVision.get(app)).isEqualTo("off");
    }

    @Test public void settingsThatRefuse() {
        assertThat(ColourVision.get(new Refusing(app))).isEqualTo("off");
        assertThat(ColourVision.set(new Refusing(app), "gray")).isFalse();
    }
}
