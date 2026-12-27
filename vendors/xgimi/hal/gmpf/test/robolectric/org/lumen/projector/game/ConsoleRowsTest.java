// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Known;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The console rows: a mark belongs to the HDMI input on screen, and without one there is nothing to mark. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class ConsoleRowsTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final GamePrefs prefs = new GamePrefs(app);
    private int changes;
    private final ConsoleRows rows = new ConsoleRows(prefs, () -> changes++);
    private final List<ResultKind> done = new ArrayList<>();

    private MenuState read() {
        MenuState.Builder b = MenuState.builder();
        rows.read(MenuState.builder().build(), b);
        return b.build();
    }

    private void set(FeatureId f, String value) { rows.set(f, value, (Result r) -> done.add(r.kind)); }

    /** The HDMI app shows {@code port}. */
    private static void shown(int port) { ReflectionHelpers.setField(InputWindow.get(), "session", port); }

    @Before
    @After
    public void noInput() { shown(InputWindow.NONE); }

    @Test
    public void theMarkIsKeptForEachInput() {
        assertThat(read().on(FeatureId.GAME_AUTO_CONSOLE)).isTrue();
        assertThat(read().on(FeatureId.GAME_HFR_CONSOLES)).isFalse();
        assertThat(read().known(FeatureId.GAME_INPUT_CONSOLE)).isEqualTo(Known.ABSENT);
        set(FeatureId.GAME_INPUT_CONSOLE, "on");
        assertThat(done).containsExactly(ResultKind.FAILED);

        shown(2);
        assertThat(read().on(FeatureId.GAME_INPUT_CONSOLE)).isFalse();
        set(FeatureId.GAME_INPUT_CONSOLE, "on");
        assertThat(read().on(FeatureId.GAME_INPUT_CONSOLE)).isTrue();
        assertWithMessage("the game mode hears of it at once").that(changes).isEqualTo(1);
        shown(1);
        assertThat(read().on(FeatureId.GAME_INPUT_CONSOLE)).isFalse();
        assertThat(prefs.marked(2)).isTrue();

        set(FeatureId.GAME_AUTO_CONSOLE, "off");
        set(FeatureId.GAME_HFR_CONSOLES, "on");
        assertWithMessage("120 Hz waits for the next input").that(changes).isEqualTo(2);
        assertThat(read().on(FeatureId.GAME_AUTO_CONSOLE)).isFalse();
        assertThat(read().on(FeatureId.GAME_HFR_CONSOLES)).isTrue();
    }
}
