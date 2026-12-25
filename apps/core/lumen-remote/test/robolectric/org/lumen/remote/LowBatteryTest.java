// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.view.KeyEvent;

import java.time.Duration;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

/** What a remote with weak batteries sends beside its keys, as a user of a TITAN Noir Max recorded it: one notice, and no key less. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class}, instrumentedPackages = AppProcess.OWN_CLASSES)
public final class LowBatteryTest {
    private static final AppProcess PROCESS = new AppProcess(LowBattery.class, RemotePairing.class);
    private static final int REPORT = KeyEvent.KEYCODE_TV_DATA_SERVICE;

    private Application app;
    private int gate = RemoteHost.FREE;

    @Before public void aProjector() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        ReflectionHelpers.setStaticField(RemotePairing.class, "sHost", new RemoteHost() {
            @Override public void remoteChanged(Context c) { }
            @Override public int promptGate(Context c, boolean bondedCase) { return gate; }
            @Override public boolean inStandby() { return false; }
        });
    }

    @After public void end() { PROCESS.end(); }

    /** True when the receiver has nothing more to do with the key. */
    private boolean press(int code) {
        boolean down = LowBattery.take(app, new KeyEvent(KeyEvent.ACTION_DOWN, code));
        boolean up = LowBattery.take(app, new KeyEvent(KeyEvent.ACTION_UP, code));
        assertThat(up).isEqualTo(down);
        shadowOf(Looper.getMainLooper()).idle();
        return up;
    }

    private static void minutes(long n) { ShadowSystemClock.advanceBy(Duration.ofMinutes(n)); }

    @Test public void theReportIsTakenAndTheKeysGoOn() {
        for (int i = 0; i < 64; i++) {
            assertThat(press(KeyEvent.KEYCODE_DPAD_LEFT)).isFalse();
            assertThat(press(REPORT)).isTrue();
        }
        assertThat(ShadowToast.shownToastCount()).isEqualTo(1);
    }

    @Test public void theUserHearsOfItEveryHalfHourAtMost() {
        press(REPORT);
        minutes(29);
        press(REPORT);
        assertThat(ShadowToast.shownToastCount()).isEqualTo(1);
        minutes(2);
        press(REPORT);
        assertThat(ShadowToast.shownToastCount()).isEqualTo(2);
    }

    /** Neither the cover of the eye protection nor the pattern of an auto keystone gets a notice over it. */
    @Test public void theNoticeWaitsUntilThePictureIsFree() {
        gate = RemoteHost.LATER;
        assertThat(press(REPORT)).isTrue();
        assertThat(ShadowToast.shownToastCount()).isEqualTo(0);
        gate = RemoteHost.FREE;
        press(REPORT);
        assertThat(ShadowToast.shownToastCount()).isEqualTo(1);
    }
}
