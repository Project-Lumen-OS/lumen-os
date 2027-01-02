// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;

import android.os.Looper;
import android.os.PowerManager;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowPowerManager;
import org.robolectric.shadows.ShadowSystemProperties;

@RunWith(RobolectricTestRunner.class)
public final class RebootTest {
    private static String requested(String value) {
        ShadowSystemProperties.override("sys.shutdown.requested", value);
        return Reboot.requested();
    }

    /** Android's own comes back when the system is down. */
    @Implements(PowerManager.class)
    public static final class Slow extends ShadowPowerManager {
        static final BlockingQueue<String> ASKED = new LinkedBlockingQueue<>();
        static final CountDownLatch DOWN = new CountDownLatch(1);

        @Implementation
        @Override
        protected void reboot(String why) {
            ASKED.add(why + (Looper.getMainLooper().isCurrentThread() ? " on the main thread" : ""));
            try {
                DOWN.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** The screen of a Z9X stood still for more than 5 s after "Restart now", and Android reported it as dead. */
    @Test @Config(shadows = Slow.class) public void aButtonDoesNotWaitForTheEndOfTheSystem() throws Exception {
        Reboot.pressed(RuntimeEnvironment.getApplication(), "lumen-ota");
        assertThat(Slow.ASKED.poll(20, TimeUnit.SECONDS)).isEqualTo("lumen-ota");
        Slow.DOWN.countDown();
    }

    @Test public void mostBootLoadersTakeAnyReason() {
        assertThat(Reboot.reason("lumen-ota")).isEqualTo("lumen-ota");
        for (String asked : new String[] {"", "0", "0userrequested", "1", "1userrequested", "1shell,userrequested"}) assertThat(requested(asked)).isEqualTo(asked);
    }

    @Test public void aWordOfTheModelStandsInFrontAndIsNoPartOfTheReason() {
        ShadowSystemProperties.override(Reboot.WORD, "shell");
        assertThat(Reboot.reason("lumen-ota")).isEqualTo("shell,lumen-ota");
        assertThat(requested("1shell,userrequested")).isEqualTo("1userrequested");
        assertThat(requested("1" + Reboot.reason("lumen-ota"))).isEqualTo("1lumen-ota");
        for (String others : new String[] {"", "0", "0userrequested", "1", "1shell", "1recovery"}) assertThat(requested(others)).isEqualTo(others);
    }
}
