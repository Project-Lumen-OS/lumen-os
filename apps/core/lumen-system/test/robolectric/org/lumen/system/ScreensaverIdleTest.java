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

/** An app without an idle owner of its own: the idle time of Android starts the screensaver, and sleep comes after 4 hours at the latest. */
@RunWith(RobolectricTestRunner.class)
public final class ScreensaverIdleTest {
    private static final int HOURS_4 = 14_400_000;
    private final Context app = RuntimeEnvironment.getApplication();

    private void store(String key, int value) { Settings.Secure.putInt(app.getContentResolver(), key, value); }

    private void stored(int sleep) {
        assertThat(Settings.Secure.getInt(app.getContentResolver(), "screensaver_activate_on_sleep", -7)).isEqualTo(1);
        assertThat(Settings.Secure.getInt(app.getContentResolver(), "screensaver_enabled", -7)).isEqualTo(1);
        assertThat(Settings.Secure.getInt(app.getContentResolver(), "sleep_timeout", -7)).isEqualTo(sleep);
    }

    @Test public void sleepComesAfter4HoursAtTheLatest() {
        assertThat(ScreensaverIdle.LONGEST_MS).isEqualTo(HOURS_4);
        for (int more : new int[] {86_400_000, -1, 0, HOURS_4 + 1}) assertWithMessage("%s", more).that(ScreensaverIdle.sleepTimeout(more)).isEqualTo(HOURS_4);
        for (int kept : new int[] {HOURS_4, 3_600_000}) assertWithMessage("%s", kept).that(ScreensaverIdle.sleepTimeout(kept)).isNull();
    }

    @Test public void aFreshAndroidTv() {
        store("screensaver_activate_on_sleep", 0);
        store("screensaver_enabled", 1);
        store("sleep_timeout", 86_400_000);
        assertThat(ScreensaverIdle.apply(app)).isTrue();
        stored(HOURS_4);
    }

    @Test public void nothingStored() {
        assertThat(ScreensaverIdle.apply(app)).isTrue();
        stored(HOURS_4);
    }

    @Test public void aShorterSleepTimeStaysAndTheScreensaverComesOn() {
        store("screensaver_enabled", 0);
        store("sleep_timeout", 1_800_000);
        assertThat(ScreensaverIdle.apply(app)).isTrue();
        stored(1_800_000);
    }

    @Test public void settingsThatRefuseAreAskedAgainAtTheNextStart() {
        assertThat(ScreensaverIdle.apply(new Refusing(app))).isFalse();
    }
}
