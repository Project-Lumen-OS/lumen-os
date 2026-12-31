// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.lumen.testkit.AndroidCalls;
import org.robolectric.annotation.Config;

/**
 * The guard over the heat of a gmpf projector is the vendor's own, and only says that the projector has to turn off. The app hears it on every connection, and it is Lumen that turns the
 * projector off, as an app of the stock did. The app starts as its family starts it.
 */
@Config(shadows = AndroidCalls.Power.class, instrumentedPackages = HeatQuestions.OWN_CLASSES)
public abstract class HeatSession extends GmpfSession implements HeatQuestions.World {
    private final GmpfFamily family;
    private final String model;
    /** The calls that give the vendor the callback. */
    private final List<String> calls;

    HeatSession(GmpfFamily family, String model, String... calls) {
        this.family = family;
        this.model = model;
        this.calls = List.of(calls);
    }

    @Before public final void aProjectorThatListensToIt() {
        family.clean();
        HeatQuestions.newProcess(app);
        HeatQuestions.processStarts(app);
        boot();
    }

    @Override protected final void boot() { family.boot(this); }

    @Override protected final void report(int type, String value) { family.report(type, value); }

    @Override public final void go(long ms) { run(ms); }

    @Test public final void eachWordOfTheGuardEndsTheProjectorInItsTime() { HeatQuestions.everyWordEndsInItsTime(app, model, this); }

    @Test public final void noOtherEventOfTheGuardEndsAnything() { HeatQuestions.noOtherEventEndsAnything(app, model, this); }

    @Test public final void theEndOfTheStartIsHeard() { HeatQuestions.theEndOfTheStartIsHeard(app, () -> Family.modules().bootCompleted(app), this); }

    /** A vendor whose heat service comes long after the others, or refuses it for minutes. */
    @Test public final void theCallbackIsGivenHoweverLongTheVendorTakes() {
        String last = calls.get(calls.size() - 1);
        Vendor.lose(last, 15);
        order();
        family.die();
        settle();
        Vendor.up = true;
        run(60_000);
        assertThat(diagnostics()).contains("Heat callback: not registered");
        run(130_000);
        assertThat(diagnostics()).contains("Heat callback: registered");
        assertThat(order().stream().filter(c -> c.startsWith(last)).toList()).hasSize(16);
        run(60_000);
        assertThat(order()).containsNoneIn(calls);
    }

    /** One for each process of the vendor, given again until it takes it: without it nobody hears of the heat. */
    @Test public final void theVendorHasTheCallbackInEachOfItsProcesses() {
        assertThat(diagnostics()).contains("Heat callback: registered");
        String last = calls.get(calls.size() - 1);
        Vendor.lose(last, 1);
        order();
        family.die();
        settle();
        assertThat(diagnostics()).contains("Heat callback: the vendor is not connected");
        Vendor.up = true;
        run(1_000);
        assertThat(diagnostics()).contains("Heat callback: not registered");
        run(5_000);
        assertThat(diagnostics()).contains("Heat callback: registered");
        List<String> asked = new ArrayList<>(calls);
        asked.set(asked.size() - 1, last + " lost");
        asked.addAll(calls);
        assertThat(order().stream().filter(c -> calls.contains(c.replace(" lost", ""))).toList()).isEqualTo(asked);
        run(60_000);
        assertThat(order()).containsNoneIn(calls);
    }
}
