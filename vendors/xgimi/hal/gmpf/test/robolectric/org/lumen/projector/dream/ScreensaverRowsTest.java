// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;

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
 * The rows of the screensaver module: each says what the module does, and a write is done once the module has it.
 * The module stays installed for the life of a process, so the test has classes of its own (instrumentedPackages).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, instrumentedPackages = "org.lumen.alone")
public final class ScreensaverRowsTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final ScreensaverRows rows = new ScreensaverRows(app);
    private final List<ResultKind> done = new ArrayList<>();

    private MenuState read() {
        MenuState.Builder b = MenuState.builder();
        rows.read(MenuState.builder().build(), b);
        return b.build();
    }

    private void set(FeatureId f, String value) { rows.set(f, value, (Result r) -> done.add(r.kind)); }

    /** The module writes on its own thread. */
    private static void work() {
        shadowOf(DreamLamp.worker().getLooper()).idle();
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void everyRowFollowsTheModule() {
        IdleOwner.install(app);
        work();
        MenuState now = read();
        assertThat(now.on(FeatureId.SETTINGS_SCREENSAVER)).isTrue();
        assertThat(now.get(FeatureId.SETTINGS_SCREENSAVER_LIGHT)).isEqualTo("low");
        assertThat(now.get(FeatureId.SETTINGS_SCREENSAVER_STANDBY)).isEqualTo("m240");
        assertThat(now.disabled(FeatureId.SETTINGS_SCREENSAVER_LIGHT)).isFalse();

        set(FeatureId.SETTINGS_SCREENSAVER_LIGHT, "lowest");
        assertThat(DreamSettings.lampLevel()).isEqualTo(DreamSettings.LAMP_LOWEST);
        set(FeatureId.SETTINGS_SCREENSAVER_LIGHT, "unchanged");
        assertThat(DreamSettings.lampLevel()).isEqualTo(DreamSettings.LAMP_UNCHANGED);
        assertThat(read().get(FeatureId.SETTINGS_SCREENSAVER_LIGHT)).isEqualTo("unchanged");
        assertThat(done).containsExactly(ResultKind.DONE, ResultKind.DONE);
        done.clear();

        set(FeatureId.SETTINGS_SCREENSAVER_STANDBY, "m60");
        assertThat(done).isEmpty();
        work();
        assertThat(done).containsExactly(ResultKind.DONE);
        assertThat(IdleOwner.turnOffMs()).isEqualTo(3_600_000L);
        assertThat(read().get(FeatureId.SETTINGS_SCREENSAVER_STANDBY)).isEqualTo("m60");

        set(FeatureId.SETTINGS_SCREENSAVER, "off");
        work();
        now = read();
        assertThat(IdleOwner.isUserOff()).isTrue();
        assertThat(now.on(FeatureId.SETTINGS_SCREENSAVER)).isFalse();
        assertThat(now.disabled(FeatureId.SETTINGS_SCREENSAVER_LIGHT)).isTrue();
        assertThat(now.disabled(FeatureId.SETTINGS_SCREENSAVER_STANDBY)).isFalse();
        done.clear();

        // a screensaver that never ends keeps the light on: there is no such choice
        set(FeatureId.SETTINGS_SCREENSAVER_STANDBY, "never");
        set(FeatureId.SETTINGS_SCREENSAVER_LIGHT, "bright");
        assertThat(done).containsExactly(ResultKind.FAILED, ResultKind.FAILED);
        assertThat(IdleOwner.turnOffMs()).isEqualTo(3_600_000L);
        assertThat(rows.available(FeatureId.SETTINGS_SCREENSAVER_PHOTOS)).isFalse();        // no Lumen Home here
    }
}
