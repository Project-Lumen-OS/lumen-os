// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.provider.Settings;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The time until the screensaver over the starts of a new projector: five minutes on every model, the HB too, and the choice of the user before that. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, instrumentedPackages = AppProcess.OWN_CLASSES)
public final class DreamDefaultsOnceTest {
    private static final long FIVE = 5 * 60_000L;
    /** What Android stores by itself. */
    private static final long FIFTEEN = 15 * 60_000L;
    private static final AppProcess PROCESS = new AppProcess(Screensaver.class, IdleOwner.class, DreamSettings.class);

    private final Application app = RuntimeEnvironment.getApplication();

    @Before public void aProjector() { PROCESS.end(); }

    @After public void over() { PROCESS.end(); }

    private void choose(long ms) { Settings.System.putLong(app.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, ms); }

    /** The app starts, and Android with it. */
    private long afterAStart() {
        PROCESS.end();
        Screensaver.install(app, null);
        DreamDefaultsOnce.apply(app);
        AppProcess.settle();
        return Settings.System.getLong(app.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, -7);
    }

    @Test public void aProjectorThatNobodyHasTouched() {
        choose(FIFTEEN);
        assertThat(afterAStart()).isEqualTo(FIVE);
        assertWithMessage("the second start").that(afterAStart()).isEqualTo(FIVE);
    }

    @Test public void theChoiceOfTheUserStays() {
        choose(FIVE);
        assertThat(afterAStart()).isEqualTo(FIVE);
        choose(FIFTEEN);
        assertWithMessage("fifteen minutes, chosen after the first start").that(afterAStart()).isEqualTo(FIFTEEN);
        choose(Integer.MAX_VALUE);
        assertThat(afterAStart()).isEqualTo(Integer.MAX_VALUE);
    }
}
