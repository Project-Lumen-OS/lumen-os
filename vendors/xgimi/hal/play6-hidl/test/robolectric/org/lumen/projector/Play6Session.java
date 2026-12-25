// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.junit.Before;
import org.junit.runner.RunWith;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowProcess;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

/** The app's process on a Play 6 in virtual time, behind its start gate and connected to a {@link Vendor} that the test plays. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {FakeHwBinder.class, FakeHwParcel.class, NamedResources.class, NoVirtualDevices.class})
public abstract class Play6Session {
    private static final long STEP_MS = 100;

    protected final Application app = RuntimeEnvironment.getApplication();

    /** What the vendor answers from the start. */
    protected void vendor() {}

    /** The modules under test, as Play6Modules installs them before the connection. */
    protected void install() {}

    @Before public final void projector() {
        ShadowProcess.setPid(4321);
        NamedResources.use(R.class);
        ReflectionHelpers.setStaticField(Device.class, "sPlay6", true);
        Vendor.reset();
        vendor();
        startApp();
    }

    /** The process starts, also a second time: nothing is left of the one before but its preferences. */
    protected final void startApp() {
        for (ShadowApplication.Wrapper w : new ArrayList<>(shadowOf(app).getRegisteredReceivers())) app.unregisterReceiver(w.broadcastReceiver);
        ReflectionHelpers.<Collection<?>>getStaticField(Hal.class, "CONNECT_LISTENERS").clear();
        ReflectionHelpers.setStaticField(Hal.class, "sGateOpen", false);
        ReflectionHelpers.setStaticField(Hal.class, "sConnected", false);
        ReflectionHelpers.setStaticField(Hal.class, "sHal", null);
        ReflectionHelpers.<Play6Gmpf2>getStaticField(Hal.class, "GMPF2").dropConnection();
        Hal.init(app);
        install();
        Hal.worker().post(() -> Hal.openGate(null));
        settle();
        Vendor.calls();
    }

    /** Every thread of the session does what is due now, and what follows from it. */
    protected final void settle() {
        for (int i = 0; i < 4; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            shadowOf(Hal.worker().getLooper()).idle();
        }
    }

    /** {@code ms} go by. */
    protected final void run(long ms) {
        for (long t = 0; t < ms; t += STEP_MS) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(STEP_MS));
            settle();
        }
    }

    /**
     * The first connection takes a moment, and then IGmpf2 is there too. The vendor's build is known from a list of hashes, which the
     * parcel of a test does not have.
     */
    protected final void connect() throws ReflectiveOperationException {
        run(1_000);
        Object guard = ReflectionHelpers.getField(ReflectionHelpers.getStaticField(Hal.class, "GMPF2"), "guard");
        for (String[] f : new String[][] {{"vendor", "org.lumen.projector.hal.Gmpf2Vendor", "V1_7_116"}, {"identity", "org.lumen.projector.hal.Gmpf2Identity", "OPEN"}}) {
            Object value = null;
            for (Object o : Class.forName(f[1]).getEnumConstants()) if (((Enum<?>) o).name().equals(f[2])) value = o;
            ReflectionHelpers.setField(guard, f[0], value);
        }
        assertThat(Hal.hasGmpf2()).isTrue();
        order();
    }

    /** The calls since the last look, without their times. */
    protected static List<String> order() {
        List<String> out = new ArrayList<>();
        for (String c : Vendor.calls()) out.add(c.substring(c.indexOf(' ') + 1));
        return out;
    }
}
