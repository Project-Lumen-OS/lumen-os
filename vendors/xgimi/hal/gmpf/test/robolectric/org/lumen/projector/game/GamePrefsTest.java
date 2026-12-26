// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.Family;
import org.lumen.system.OldImage;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The file of the settings for consoles, as an older version left it and as this one writes it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = OldImage.class)
public final class GamePrefsTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final GamePrefs prefs = new GamePrefs(app);

    /** The update came from an image that had other names, while a game ran on HDMI 2, whose settings wait for their input. */
    @Test
    public void whatAnOlderVersionKeptIsStillGivenBack() {
        app.getSharedPreferences("z9x_game", Context.MODE_PRIVATE).edit().putBoolean("applied_2", true).putInt("prev_state_2", GameState.AUTO).putInt("prev_opt_2", 0).putInt("set_opt_2", 1)
                .putInt("restore_attempts_2", 1).putBoolean("restore_deferred_2", true).putInt("prev_panel_2", 2).putBoolean("set_allm_2", false)
                .putBoolean("console_port_1", true).putBoolean("auto_console", false).putBoolean("hfr_consoles", true)
                .putBoolean("u120_pending", true).putBoolean("kst_neutral", true).commit();
        OldImage.replaced();
        Family.modules().oldPreferences(app);
        GamePrefs prefs = new GamePrefs(app);
        assertThat(prefs.load(1)).isNull();
        GameHold.Kept k = prefs.load(2);
        assertThat(new int[] {k.mode, k.option, k.set, k.tries}).isEqualTo(new int[] {GameState.AUTO, 0, 1, 1});
        assertThat(prefs.marked(1)).isTrue();
        assertThat(prefs.marked(2)).isFalse();
        assertThat(prefs.consoles()).isFalse();
        assertThat(prefs.fastConsoles()).isTrue();
        assertThat(prefs.owesUltra()).isTrue();
        assertThat(prefs.fullFrame()).isTrue();

        assertThat(prefs.save(2, null)).isTrue();
        assertThat(prefs.load(2)).isNull();
        assertWithMessage("nothing of the old version is left").that(app.getSharedPreferences("lumen_game", Context.MODE_PRIVATE).getAll().keySet())
                .containsExactly("console_port_1", "auto_console", "hfr_consoles", "u120_pending", "kst_neutral");
    }

    @Test
    public void eachInputHasItsOwn() {
        assertWithMessage("on as it comes").that(prefs.consoles()).isTrue();
        assertWithMessage("off as it comes").that(prefs.fastConsoles()).isFalse();
        assertThat(prefs.save(1, new GameHold.Kept(GameState.OFF, 0, 2, 0))).isTrue();
        assertThat(prefs.load(2)).isNull();
        GameHold.Kept k = new GamePrefs(app).load(1);
        assertThat(new int[] {k.mode, k.option, k.set, k.tries}).isEqualTo(new int[] {GameState.OFF, 0, 2, 0});
    }

    @Test
    public void aKeystoneByHandIsNoFullFrame() {
        assertWithMessage("nobody knows").that(prefs.fullFrame()).isFalse();
        GamePrefs.keystoneFullFrame(app, "test");
        assertThat(prefs.fullFrame()).isTrue();
        GamePrefs.keystoneChanged(app, "test");
        assertThat(prefs.fullFrame()).isFalse();
    }

    @Test
    public void theCopiesOfTheOldMenuGo() {
        SharedPreferences panel = app.getSharedPreferences("lumen_panel", Context.MODE_PRIVATE);
        panel.edit().putInt("game_mode", 1).putBoolean("ultra_120", true).putBoolean("another", true).commit();
        GamePrefs.forgetCopies(app);
        assertThat(panel.getAll().keySet()).containsExactly("another");
    }
}
