// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.os.Handler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hal.AidlTransport;
import org.lumen.hal.GmpfHash;
import org.lumen.projector.hal.Gmpf;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.hal.VendorEvents;
import org.lumen.projector.power.HeatEvents;
import org.lumen.testkit.AndroidCalls;
import org.lumen.testkit.AppProcess;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** The guard over the heat of the MT9681 projectors, the Dangbei among them, is the vendor's own: what it says turns the projector off, and nothing else does. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {FakeServices.class, AndroidCalls.Power.class})
public final class Mt9681HeatTest implements HeatQuestions.World {
    private static final String CALLBACK = "Temperature 1(callback)";

    private final Application app = RuntimeEnvironment.getApplication();

    @Before public void aProjectorThatListensToIt() {
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", "G0111");
        nothingLeft();
        Vendor.reset();
        FakeServices.hash = GmpfHash.X50;
        FakeServices.words = true;
        HeatQuestions.newProcess(app);
        HeatQuestions.processStarts(app);
        VendorEvents.install();
        go(100);
    }

    @After public void nothingLeft() {
        FakeServices.words = false;
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        ReflectionHelpers.<List<?>>getStaticField(Gmpf.class, "AGAIN").clear();
        ((Handler) ReflectionHelpers.callStaticMethod(HalThread.class, "h")).removeCallbacksAndMessages(null);
        HeatQuestions.newProcess(app);
    }

    @Override public void says(int type, String text) { FakeServices.heatEvent(type, text); }

    @Override public void go(long ms) { AppProcess.run(ms, 100); }

    private static int given() {
        int n = 0;
        for (String c : new ArrayList<>(Vendor.calls())) if (c.endsWith(" " + CALLBACK)) n++;
        return n;
    }

    @Test public void eachWordOfTheGuardEndsTheProjectorInItsTime() { HeatQuestions.everyWordEndsInItsTime(app, "g0111", this); }

    /** The same table: the SystemUI of the Dangbei was read too. */
    @Test public void noOtherEventOfTheGuardEndsAnything() { HeatQuestions.noOtherEventEndsAnything(app, "g0153", this); }

    @Test public void theEndOfTheStartIsHeard() { HeatQuestions.theEndOfTheStartIsHeard(app, () -> Family.modules().bootCompleted(app), this); }

    /** The vendor adds each callback to its list, so one more would only be one more. One too few, and nobody hears of the heat: it is looked for as long as it takes. */
    @Test public void theVendorHasTheCallbackInEachOfItsProcesses() {
        assertThat(HeatEvents.describe()).startsWith("registered");
        assertThat(given()).isEqualTo(1);
        VendorEvents.onScreenOn();
        go(5_000);
        assertThat(given()).isEqualTo(0);
        Vendor.up = false;
        FakeServices.die(true);
        go(600_000);
        assertThat(HeatEvents.describe()).startsWith("not registered: waits for the vendor");
        Vendor.up = true;
        go(2_100);
        assertThat(given()).isEqualTo(1);
        assertThat(HeatEvents.describe()).startsWith("registered");
    }
}
