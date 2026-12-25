// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ServiceManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hal.AidlTransport;
import org.lumen.hal.GmpfHash;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowServiceManager;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/**
 * The event callbacks of the vendor of the MT9681 projectors: a vendor process that starts again has none, and gets them as soon
 * as it answers, not at the next screen on.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = VendorEventsTest.Services.class)
public final class VendorEventsTest {
    private static final String GMPF = "xgimi.hardware.gmpf.I";
    private static final int GET_VERSION = 0x00FFFFFF, GET_HASH = 0x00FFFFFE;

    /** The calls that reached a vendor: "IGmTvManager 1". */
    private static final List<String> CALLS = new ArrayList<>();
    /** The vendor process that runs now, null while none does. */
    private static Process vendor;

    private final List<Boolean> connected = new ArrayList<>();

    private static final class Process {
        final List<IBinder.DeathRecipient> watchers = new ArrayList<>();
    }

    @Implements(value = ServiceManager.class, isInAndroidSdk = false)
    public static final class Services extends ShadowServiceManager {
        @Implementation protected static IBinder checkService(String name) {
            if (!name.startsWith(GMPF)) return ShadowServiceManager.checkService(name);
            return vendor == null ? null : new Service(vendor, name.substring(0, name.indexOf('/')));
        }
    }

    private static final class Service extends Binder {
        private final Process process;
        private final String descriptor;

        Service(Process process, String descriptor) {
            this.process = process;
            this.descriptor = descriptor;
        }

        @Override public boolean isBinderAlive() { return process == vendor; }

        @Override public void linkToDeath(DeathRecipient r, int flags) { process.watchers.add(r); }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            data.enforceInterface(descriptor);
            reply.writeNoException();
            if (code == GET_VERSION) reply.writeInt(1);
            else if (code == GET_HASH) reply.writeString(GmpfHash.X50);
            else CALLS.add(descriptor.substring(descriptor.lastIndexOf('.') + 1) + " " + code);
            return true;
        }
    }

    @Before public void app() {
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", "G0111");
        nothingLeft();
        vendor = new Process();
        X50VendorEvents.install(connected::add);
    }

    @After public void nothingLeft() {
        vendor = null;
        CALLS.clear();
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        ReflectionHelpers.<List<?>>getStaticField(Gmpf.class, "AGAIN").clear();
        ((Handler) ReflectionHelpers.callStaticMethod(HalThread.class, "h")).removeCallbacksAndMessages(null);
    }

    private static void run(long seconds) {
        shadowOf(((Handler) ReflectionHelpers.callStaticMethod(HalThread.class, "h")).getLooper()).idleFor(Duration.ofSeconds(seconds));
    }

    private static void die() {
        Process p = vendor;
        vendor = null;
        for (IBinder.DeathRecipient r : p.watchers) r.binderDied();
    }

    @Test public void aVendorThatStartsAgainGetsTheCallbacksAsSoonAsItAnswers() {
        run(0);
        assertThat(CALLS).containsExactly("IGmTvManager 1", "IGmAudioManager 1").inOrder();
        assertThat(connected).containsExactly(true);
        CALLS.clear();
        die();
        run(7);
        assertThat(CALLS).isEmpty();
        vendor = new Process();
        run(2);
        assertThat(CALLS).containsExactly("IGmTvManager 1", "IGmAudioManager 1").inOrder();
        assertThat(connected).containsExactly(true, true);
    }

    @Test public void theyAreSentOnceForEachVendorProcess() {
        run(0);
        X50VendorEvents.onScreenOn();
        run(200);
        assertThat(CALLS).hasSize(2);
        die();
        vendor = new Process();
        X50VendorEvents.onScreenOn();                          // the start after the death runs first
        run(200);
        assertThat(CALLS).hasSize(4);
        assertThat(connected).containsExactly(true, true);
    }

    /** The screen goes on between two looks for the vendor: the picture values are not asked for a second time, the screen on has them checked itself. */
    @Test public void aScreenOnThatFindsTheNewVendorFirstTellsIt() {
        run(0);
        CALLS.clear();
        die();
        run(1);
        vendor = new Process();
        X50VendorEvents.onScreenOn();
        run(200);
        assertThat(CALLS).containsExactly("IGmAudioManager 1", "IGmTvManager 1").inOrder();
        assertThat(connected).containsExactly(true, false).inOrder();
    }
}
