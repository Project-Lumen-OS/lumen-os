// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import java.util.List;

import org.junit.Test;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.power.HeatEvents;
import org.lumen.testkit.AndroidCalls;
import org.robolectric.annotation.Config;

/** The guard over the heat of the Play 6 is the vendor's own: what it says turns the projector off, and nothing else does. The app starts as on a projector, up to the end of its start. */
@Config(shadows = AndroidCalls.Power.class, instrumentedPackages = HeatQuestions.OWN_CLASSES)
public final class Play6HeatTest extends Play6Session implements HeatQuestions.World {
    private static final String CONNECT = "432(pid, callback)", LISTEN = "440(pid, callback)";

    private App started;

    @Override protected void install() {
        HeatQuestions.newProcess(app);
        started = HeatQuestions.processStarts(app);
    }

    @Override public void says(int type, String text) { FakeHwBinder.heatEvent(type, text); }

    @Override public void go(long ms) { run(ms); }

    @Test public void eachWordOfTheGuardEndsTheProjectorInItsTime() { HeatQuestions.everyWordEndsInItsTime(app, "g0058", this); }

    @Test public void noOtherEventOfTheGuardEndsAnything() { HeatQuestions.noOtherEventEndsAnything(app, "g0058", this); }

    @Test public void theEndOfTheStartIsHeard() {
        HeatQuestions.theEndOfTheStartIsHeard(app, () -> {
            for (ModuleStep s : Family.modules().steps(started)) if (s.name.equals("heat end")) s.run();
        }, this);
    }

    @Test public void theVendorHasTheCallbackInEachOfItsProcesses() {
        run(1_000);
        assertThat(HeatEvents.describe()).startsWith("registered");
        order();
        Vendor.die(false);
        run(1_000);
        assertThat(order()).containsAtLeast(CONNECT, LISTEN).inOrder();
        run(60_000);
        assertThat(order()).containsNoneIn(List.of(CONNECT, LISTEN));
    }
}
