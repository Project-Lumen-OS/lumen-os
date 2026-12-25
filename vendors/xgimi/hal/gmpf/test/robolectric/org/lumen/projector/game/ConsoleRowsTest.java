// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * The console rows: a mark belongs to the HDMI input on screen, and without one there is nothing to mark.
 * The module stays installed for the life of a process, so the test has classes of its own (instrumentedPackages).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, instrumentedPackages = "org.lumen.alone")
public final class ConsoleRowsTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final ConsoleRows rows = new ConsoleRows(app);
    private final List<ResultKind> done = new ArrayList<>();

    private MenuState read() {
        MenuState.Builder b = MenuState.builder();
        rows.read(MenuState.builder().build(), b);
        return b.build();
    }

    private void set(FeatureId f, String value) { rows.set(f, value, (Result r) -> done.add(r.kind)); }

    private void shown(int port, boolean active) {
        GameProfile.onHdmiEvent(app, new Intent().putExtra("port", port).putExtra("active", active).putExtra("reason", "test"));
    }

    @Test
    public void theMarkIsKeptForEachInput() {
        assertThat(read().on(FeatureId.GAME_AUTO_CONSOLE)).isTrue();
        assertThat(read().on(FeatureId.GAME_HFR_CONSOLES)).isFalse();
        assertThat(read().on(FeatureId.GAME_INPUT_CONSOLE)).isNull();
        set(FeatureId.GAME_INPUT_CONSOLE, "on");
        assertThat(done).containsExactly(ResultKind.FAILED);

        GameProfile.install(app);
        shown(2, true);
        assertThat(read().on(FeatureId.GAME_INPUT_CONSOLE)).isFalse();
        set(FeatureId.GAME_INPUT_CONSOLE, "on");
        assertThat(read().on(FeatureId.GAME_INPUT_CONSOLE)).isTrue();
        shown(2, false);
        shown(1, true);
        assertThat(read().on(FeatureId.GAME_INPUT_CONSOLE)).isFalse();
        assertThat(GameProfile.isConsolePort(app, 2)).isTrue();
        shown(1, false);

        set(FeatureId.GAME_AUTO_CONSOLE, "off");
        set(FeatureId.GAME_HFR_CONSOLES, "on");
        assertThat(read().on(FeatureId.GAME_AUTO_CONSOLE)).isFalse();
        assertThat(read().on(FeatureId.GAME_HFR_CONSOLES)).isTrue();
    }
}
