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
import org.lumen.projector.Family;
import org.lumen.testkit.AppProcess;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The time until the screensaver over the starts of a projector: what Android has, the Never of the stock where that is proven, and the choice of the user before both. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, instrumentedPackages = AppProcess.OWN_CLASSES)
public final class DreamDefaultsOnceTest {
    /** Android TV's own, which Lumen keeps. */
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
        long own = Family.DREAM_DEFAULT_NEVER ? Integer.MAX_VALUE : FIFTEEN;
        assertThat(afterAStart()).isEqualTo(own);
        assertWithMessage("the second start").that(afterAStart()).isEqualTo(own);
    }

    @Test public void theChoiceOfTheUserStays() {
        choose(5 * 60_000L);
        assertThat(afterAStart()).isEqualTo(5 * 60_000L);
        choose(FIFTEEN);
        assertWithMessage("fifteen minutes, chosen after the first start").that(afterAStart()).isEqualTo(FIFTEEN);
        choose(Integer.MAX_VALUE);
        assertThat(afterAStart()).isEqualTo(Integer.MAX_VALUE);
    }
}
