// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.lumen.projector.power.GmpfHeat;
import org.lumen.projector.power.HeatEvents;
import org.lumen.testkit.AndroidCalls;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;

/** How the app asks the vendor for its events: two calls for each kind, in the order of stock, and none of them twice on one connection. */
@Config(shadows = AndroidCalls.Power.class)
public final class Play6EventsTest extends Play6Session {
    private static final List<String> CODES = Arrays.asList("298", "306", "235", "242", "215", "227");

    /** The codes of the registrations since the last look; "306 lost" is one that did not arrive. */
    private static List<String> asked() {
        List<String> out = new ArrayList<>();
        for (String c : order()) {
            String code = c.replaceAll("\\(.*", "");
            if (CODES.contains(code)) out.add(code + (c.endsWith(" lost") ? " lost" : ""));
        }
        return out;
    }

    /** the whole call as the vendor's stand-in names it */
    private String call(String code) {
        Vendor.die(false);
        run(1_000);
        for (String c : order()) if (c.startsWith(code + "(")) return c;
        throw new AssertionError("no " + code);
    }

    @Test public void everyConnectionAsksOnceForEachKind() {
        Vendor.die(false);
        run(600);
        assertThat(asked()).containsExactlyElementsIn(CODES).inOrder();
        assertThat(Hal.isPowerListenerRegistered()).isTrue();
        run(10_000);
        assertThat(asked()).isEmpty();
    }

    /** a call that did not arrive is sent again after a second, alone, and three times at most */
    @Test public void onlyACallThatDidNotArriveIsRepeated() {
        String listen = call("306"), connect = call("235");
        Vendor.lose(listen, 1);
        Vendor.lose(connect, 5);
        Vendor.die(false);
        run(600);
        assertThat(asked()).containsExactly("298", "306 lost", "235 lost", "215", "227").inOrder();
        assertThat(Hal.isPowerListenerRegistered()).isFalse();
        assertThat(Hal.describePowerListener()).contains("failed");
        run(1_000);
        assertThat(asked()).containsExactly("306", "235 lost").inOrder();
        run(10_000);
        assertWithMessage("three times in all").that(asked()).containsExactly("235 lost");
    }

    /** a call that arrived is not repeated, whatever its answer; the one behind it still goes */
    @Test public void aCallWithABadAnswerIsNotRepeated() {
        String connect = call("235");
        Vendor.refuse(connect);
        Vendor.die(false);
        run(600);
        assertThat(asked()).containsExactly("298", "306", "235", "215", "227").inOrder();
        run(10_000);
        assertThat(asked()).containsExactly("242");
        assertThat(Hal.isPowerListenerRegistered()).isTrue();
    }

    @Test public void aKindThatIsSwitchedOffIsNotAskedFor() {
        ShadowSystemProperties.override(Hal.POWER_LISTENER_SWITCH, "0");
        Vendor.die(false);
        run(600);
        assertThat(asked()).containsExactly("298", "306", "215", "227").inOrder();
        assertThat(Hal.describePowerListener()).contains(Hal.POWER_LISTENER_SWITCH + "=0");
    }

    // ------------------------------------------------------------------ the guard over the heat, which is the vendor's
    private final HeatQuestions.World guard = new HeatQuestions.World() {
        @Override public void says(int type, String text) { FakeHwBinder.heatEvent(type, text); }

        @Override public void go(long ms) { run(ms); }
    };

    @Override protected void install() {
        HeatQuestions.newProcess(app);
        GmpfHeat.install(app);
    }

    @Test public void eachWordOfTheHeatGuardEndsTheProjectorInItsTime() { HeatQuestions.everyWordEndsInItsTime(app, "g0058", guard); }

    @Test public void noOtherEventOfTheHeatGuardEndsAnything() { HeatQuestions.noOtherEventEndsAnything(app, "g0058", guard); }

    @Test public void theVendorHasTheHeatCallbackInEachOfItsProcesses() {
        assertThat(HeatEvents.describe()).startsWith("registered");
        order();
        Vendor.die(false);
        run(1_000);
        assertThat(order()).containsAtLeast("432(pid, callback)", "440(pid, callback)").inOrder();
        run(60_000);
        assertThat(order()).isEmpty();
    }
}
