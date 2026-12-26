// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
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
 * The rows of the screensaver: each says what it does, and a write is done once it is stored.
 * It stays installed for the life of a process, so the test has classes of its own (instrumentedPackages).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, instrumentedPackages = "org.lumen.alone")
public final class ScreensaverRowsTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final ScreensaverRows rows = new ScreensaverRows(app, true);
    private final List<ResultKind> done = new ArrayList<>();

    private MenuState read() { return read(MenuState.builder().build()); }

    private MenuState read(MenuState device) {
        MenuState.Builder b = MenuState.builder();
        rows.read(device, b);
        return b.build();
    }

    private void set(FeatureId f, String value) { rows.set(f, value, (Result r) -> done.add(r.kind)); }

    /** The module writes on its own thread. */
    private static void work() {
        shadowOf(Screensaver.worker().getLooper()).idle();
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void everyRowFollowsTheModule() {
        Screensaver.install(app, null);
        work();
        MenuState now = read();
        assertThat(now.on(FeatureId.SETTINGS_SCREENSAVER)).isTrue();
        assertThat(now.get(FeatureId.SETTINGS_SCREENSAVER_LIGHT)).isEqualTo("low");
        assertThat(now.get(FeatureId.SETTINGS_SCREENSAVER_STANDBY)).isEqualTo("m240");
        assertThat(now.disabled(FeatureId.SETTINGS_SCREENSAVER_LIGHT)).isFalse();

        // the vendor holds the light at these stops of the iris, for a screensaver too
        for (String iris : new String[] {"dynamic", "f5", "f5_5", "f7", "f2", null}) {
            now = read(MenuState.builder().put(FeatureId.PICTURE_IRIS, iris).build());
            assertWithMessage("" + iris).that(now.disabled(FeatureId.SETTINGS_SCREENSAVER_LIGHT)).isEqualTo(iris != null && !iris.equals("f2"));
        }
        assertThat(new ScreensaverRows(app, false).available(FeatureId.SETTINGS_SCREENSAVER_LIGHT)).isFalse();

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
