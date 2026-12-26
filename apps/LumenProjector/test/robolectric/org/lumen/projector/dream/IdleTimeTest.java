// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.io.IOException;
import java.io.StringReader;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** An update gives five minutes until the screensaver to whoever has never chosen a time, and takes no choice away. */
@RunWith(RobolectricTestRunner.class)
public final class IdleTimeTest {
    private static final long MINUTE = 60_000L;

    private final Application app = RuntimeEnvironment.getApplication();
    private final SharedPreferences prefs = app.getSharedPreferences("idle", Context.MODE_PRIVATE);
    private int asked;

    @Before public void aProjectorInUse() { for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1); }

    private void stored(long ms) { Settings.System.putLong(app.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, ms); }

    /** The app starts, over what Android says of its settings. */
    private long afterAStart(String dump) {
        IdleTime.decide(app, prefs, () -> {
            asked++;
            return new StringReader(dump);
        });
        return Settings.System.getLong(app.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, -7);
    }

    /** As SettingsProvider of Android 14 prints it. The same names stand in other tables too. */
    private static String writtenBy(String pkg) {
        return "SECURE SETTINGS (user 0)\nversion: 220\n_id:3 name:screen_off_timeout pkg:com.example value:1 default:1 defaultSystemSet:true\n\n"
                + "SYSTEM SETTINGS (user 0)\nversion: 220\n_id:8 name:volume_music pkg:com.example value:5 default:5 defaultSystemSet:true\n"
                + (pkg == null ? "" : "_id:14 name:screen_off_timeout pkg:" + pkg + " value:900000 default:900000 defaultSystemSet:true\n")
                + "\nLINEAGE SYSTEM SETTINGS (user 0)\n";
    }

    @Test public void theFifteenMinutesOfAndroidBecomeFive() {
        stored(15 * MINUTE);
        assertThat(afterAStart(writtenBy("android"))).isEqualTo(5 * MINUTE);
        stored(15 * MINUTE);                                    // chosen later on
        assertThat(afterAStart(writtenBy("android"))).isEqualTo(15 * MINUTE);
        assertThat(asked).isEqualTo(1);
    }

    @Test public void fifteenMinutesThatSomebodyHasChosenStay() {
        for (String pkg : new String[] {"com.android.tv.settings", "org.lumen.projector"}) {
            prefs.edit().clear().commit();
            stored(15 * MINUTE);
            assertThat(afterAStart(writtenBy(pkg))).isEqualTo(15 * MINUTE);
            assertThat(afterAStart(writtenBy("android"))).isEqualTo(15 * MINUTE);
        }
    }

    @Test public void anyOtherTimeStaysAndNobodyIsAsked() {
        for (long ms : new long[] {MINUTE, 30 * MINUTE, Integer.MAX_VALUE}) {
            prefs.edit().clear().commit();
            stored(ms);
            assertThat(afterAStart(writtenBy("android"))).isEqualTo(ms);
        }
        assertThat(asked).isEqualTo(0);
    }

    @Test public void whileNobodySaysWhoWroteItTheTimeStaysAndTheNextStartAsksAgain() {
        stored(15 * MINUTE);
        String[] none = {"", "Permission Denial: can't dump SettingsProvider\n", "SYSTEM SETTINGS (user 0)\nversion: 220\n",
                "SYSTEM SETTINGS (user 0)\n_id:14 name:screen_off_timeout value:900000\n\n"};
        for (String dump : none) assertThat(afterAStart(dump)).isEqualTo(15 * MINUTE);
        IdleTime.decide(app, prefs, () -> { throw new IOException("the service is away"); });
        assertThat(afterAStart(writtenBy("android"))).isEqualTo(5 * MINUTE);
    }

    @Test public void aNewProjectorNeedsNoAnswer() {
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 0);
        stored(15 * MINUTE);
        assertThat(afterAStart("")).isEqualTo(5 * MINUTE);
        assertThat(asked).isEqualTo(0);
    }

    @Test public void aTimeThatIsNotStoredIsNoChoice() {
        assertThat(afterAStart(writtenBy(null))).isEqualTo(5 * MINUTE);
    }
}
