// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;

import android.app.Instrumentation;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hdmi.SleepSource;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowInstrumentation;
import org.robolectric.util.ReflectionHelpers;

/** The sleep of the MT9681 family: the vendor's step, then the system power key. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = Mt9681SleepPathTest.Keys.class)
public final class Mt9681SleepPathTest {
    private static final List<String> DID = Collections.synchronizedList(new ArrayList<>());

    /** The keys that the app injects. */
    @Implements(Instrumentation.class)
    public static class Keys extends ShadowInstrumentation {
        @Implementation
        protected void sendKeyDownUpSync(int key) { DID.add(key == KeyEvent.KEYCODE_POWER ? "power key" : "key " + key); }
    }

    @Before
    public void vendor() {
        DID.clear();
        SleepSource.setVendorPrepare(c -> DID.add("vendor sleep"));
    }

    @After
    public void awake() {
        SleepSource.setVendorPrepare(null);
        ReflectionHelpers.setStaticField(VendorSleep.class, "sPoweringOff", false);
    }

    private static void sleep() throws Exception {
        new Mt9681SleepPath().sleep(RuntimeEnvironment.getApplication(), "power key");
        for (Thread t : Thread.getAllStackTraces().keySet()) if ("lumen-standby".equals(t.getName())) t.join(60_000);
    }

    @Test
    public void theVendorsStepComesBeforeThePowerKey() throws Exception {
        sleep();
        assertThat(DID).containsExactly("vendor sleep", "power key").inOrder();
    }

    /** Stock powers off instead of every fifteenth sleep of a boot: a power key then would only disturb the shutdown. */
    @Test
    public void thePowerOffThatStockChoosesSendsNoKey() throws Exception {
        SleepSource.setVendorPrepare(c -> ReflectionHelpers.setStaticField(VendorSleep.class, "sPoweringOff", true));
        sleep();
        assertThat(DID).isEmpty();
    }
}
