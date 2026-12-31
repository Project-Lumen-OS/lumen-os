// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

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
    /** A service of it that is not there yet. */
    private static String late;

    private final List<Boolean> connected = new ArrayList<>();

    private static final class Process {
        final List<IBinder.DeathRecipient> watchers = new ArrayList<>();
    }

    @Implements(value = ServiceManager.class, isInAndroidSdk = false)
    public static final class Services extends ShadowServiceManager {
        @Implementation protected static IBinder checkService(String name) {
            if (!name.startsWith(GMPF)) return ShadowServiceManager.checkService(name);
            return vendor == null || late != null && name.contains(late) ? null : new Service(vendor, name.substring(0, name.indexOf('/')));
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
        VendorEvents.whenConnected(connected::add);
        VendorEvents.install();
    }

    @After public void nothingLeft() {
        vendor = null;
        late = null;
        CALLS.clear();
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        ReflectionHelpers.<List<?>>getStaticField(Gmpf.class, "AGAIN").clear();
        ReflectionHelpers.<List<?>>getStaticField(VendorEvents.class, "CONNECTED").clear();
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
        assertThat(CALLS).containsExactly("ITemperatureManager 1", "IGmTvManager 1", "IGmAudioManager 1").inOrder();
        assertThat(connected).containsExactly(true);
        CALLS.clear();
        die();
        run(7);
        assertThat(CALLS).isEmpty();
        vendor = new Process();
        run(2);
        assertThat(CALLS).containsExactly("ITemperatureManager 1", "IGmTvManager 1", "IGmAudioManager 1").inOrder();
        assertThat(connected).containsExactly(true, true);
    }

    @Test public void theyAreSentOnceForEachVendorProcess() {
        run(0);
        VendorEvents.onScreenOn();
        run(200);
        assertThat(CALLS).hasSize(3);
        die();
        vendor = new Process();
        VendorEvents.onScreenOn();                          // the start after the death runs first
        run(200);
        assertThat(CALLS).hasSize(6);
        assertThat(connected).containsExactly(true, true);
    }

    /** Without its events neither the vendor's sound nor its eARC would reach the audio HAL until the screen goes off and on. */
    @Test public void aSoundServiceThatComesLaterGetsItsCallbackToo() {
        late = "IGmAudioManager";
        run(9);
        assertThat(CALLS).containsExactly("ITemperatureManager 1", "IGmTvManager 1");
        late = null;
        run(2);
        assertThat(CALLS).containsExactly("ITemperatureManager 1", "IGmTvManager 1", "IGmAudioManager 1").inOrder();
        assertThat(connected).containsExactly(true);
    }

    @Test public void theTvEventsDoNotWaitForTheSound() {
        late = "IGmTvManager";
        run(9);
        assertThat(CALLS).containsExactly("ITemperatureManager 1", "IGmAudioManager 1");
        assertThat(connected).isEmpty();
        late = null;
        run(2);
        assertThat(connected).containsExactly(true);
    }

    /** After two minutes nobody looks any more, and the next screen on asks. */
    @Test public void aServiceThatDoesNotComeIsNotLookedForForEver() {
        late = "IGmAudioManager";
        run(121);
        late = null;
        run(600);
        assertThat(CALLS).containsExactly("ITemperatureManager 1", "IGmTvManager 1");
        VendorEvents.onScreenOn();
        run(0);
        assertThat(CALLS).containsExactly("ITemperatureManager 1", "IGmTvManager 1", "IGmAudioManager 1").inOrder();
    }

    /** The screen goes on between two looks for the vendor: the picture values are not asked for a second time, the screen on has them checked itself. */
    @Test public void aScreenOnThatFindsTheNewVendorFirstTellsIt() {
        run(0);
        CALLS.clear();
        die();
        run(1);
        vendor = new Process();
        VendorEvents.onScreenOn();
        run(200);
        assertThat(CALLS).containsExactly("ITemperatureManager 1", "IGmAudioManager 1", "IGmTvManager 1").inOrder();
        assertThat(connected).containsExactly(true, false).inOrder();
    }
}
