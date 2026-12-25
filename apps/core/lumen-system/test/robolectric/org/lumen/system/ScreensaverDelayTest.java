// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;
import android.provider.Settings;

import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** The row Start after of the screensaver over Android's screen_off_timeout. */
@RunWith(RobolectricTestRunner.class)
public final class ScreensaverDelayTest {
    private static final List<String> STOCK = List.of("never", "m1", "m5", "m10", "m30", "m60"), TV = List.of("m5", "m15", "m30", "m60", "m120");
    private final Context app = RuntimeEnvironment.getApplication();

    private void store(long ms) { Settings.System.putLong(app.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, ms); }

    private long stored() { return Settings.System.getLong(app.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, -7); }

    @Test public void everyChoiceIsStoredAndReadBack() {
        assertWithMessage("nothing stored").that(ScreensaverDelay.get(app)).isEqualTo("never");
        long[] ms = {Integer.MAX_VALUE, 60_000L, 300_000L, 600_000L, 1_800_000L, 3_600_000L};
        for (int i = 0; i < ms.length; i++) {
            assertWithMessage(STOCK.get(i)).that(ScreensaverDelay.set(app, STOCK.get(i))).isTrue();
            assertWithMessage(STOCK.get(i)).that(stored()).isEqualTo(ms[i]);
        }
    }

    @Test public void aTimeOutsideTheListIsOfferedAtItsPlace() {
        store(900_000L);     // the default of Android
        assertThat(ScreensaverDelay.get(app)).isEqualTo("m15");
        assertThat(ScreensaverDelay.options(STOCK, "m15")).containsExactly("never", "m1", "m5", "m10", "m15", "m30", "m60").inOrder();
        assertThat(ScreensaverDelay.options(TV, "never")).containsExactly("never", "m5", "m15", "m30", "m60", "m120").inOrder();
        assertThat(ScreensaverDelay.options(TV, "m240")).containsExactly("m5", "m15", "m30", "m60", "m120", "m240").inOrder();
        for (String none : new String[] {"m5", "never", "m2000", null}) assertWithMessage("%s", none).that(ScreensaverDelay.options(STOCK, none)).isEqualTo(STOCK);
        assertThat(ScreensaverDelay.token(0)).isEqualTo("never");
        assertThat(ScreensaverDelay.token(-1)).isEqualTo("never");
        assertWithMessage("under a minute").that(ScreensaverDelay.token(10_000L)).isEqualTo("m1");
    }

    @Test public void anythingElseWritesNothing() {
        store(300_000L);
        for (String bad : new String[] {null, "", "m0", "m", "5", "m01", "m99999", "always"}) {
            assertWithMessage("%s", bad).that(ScreensaverDelay.set(app, bad)).isFalse();
            assertWithMessage("%s", bad).that(stored()).isEqualTo(300_000L);
        }
        assertThat(ScreensaverDelay.set(new Refusing(app), "m10")).isFalse();
        assertThat(ScreensaverDelay.get(new Refusing(app))).isNull();
    }
}
