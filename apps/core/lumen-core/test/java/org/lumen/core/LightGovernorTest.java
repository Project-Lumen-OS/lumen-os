// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/**
 * LightGovernor: the safety of the light lives in Core, not in a module. A module that asks above the user's light or
 * below the floor is clamped; one that writes too fast is limited; another module is busy; a holder that dies, is
 * removed or goes silent gets its light back at once; a sleep parks it for the wake; a restart of Core gives back what
 * the RAM marks say. Every case on a recording family light.
 */
public final class LightGovernorTest {
    static final CoreCalls.Caller A = new CoreCalls.Caller(true, false, "uid:10077 a", 10077, "org.lumen.module.a");
    static final CoreCalls.Caller B = new CoreCalls.Caller(true, false, "uid:10078 b", 10078, "org.lumen.module.b");

    static final class Hal implements LightGovernor.Hal {
        final List<String> calls = new ArrayList<>();
        int user = 800;
        boolean userOff, paused, failDim, failOff;

        @Override public int user() { calls.add("user"); return user; }

        @Override public void dim(int p) throws Exception {
            if (failDim) throw new IllegalStateException("refused");
            calls.add("dim " + p);
        }

        @Override public void back() { calls.add("back"); }

        @Override public void off() throws Exception {
            if (failOff) throw new IllegalStateException("refused");
            calls.add("off");
        }

        @Override public void on() { calls.add("on"); }

        @Override public boolean userOff() { return userOff; }

        @Override public boolean paused() { calls.add("paused"); return paused; }
    }

    static final class Marks implements LightGovernor.Journal {
        final Map<String, Boolean> m = new HashMap<>();

        @Override public boolean owed(String kind) { return m.getOrDefault(kind, false); }

        @Override public void owe(String kind, boolean held) { m.put(kind, held); }
    }

    Hal hal;
    Marks marks;
    long[] now;
    CoreEvents events;
    LightGovernor g;
    static final LightGovernor.Limits LIM = new LightGovernor.Limits(0, 1000, 80, 40, 1500, 2000);

    @BeforeEach void setUp() {
        hal = new Hal();
        marks = new Marks();
        now = new long[] {1000};
        events = new CoreEvents();
        g = new LightGovernor(hal, LIM, marks, () -> now[0], events);
    }

    private Map<String, Object> call(CoreCalls.Caller who, String verb, Object permille) throws Exception {
        Map<String, Object> a = new HashMap<>();
        if (permille != null) a.put(CoreProtocol.KEY_PERMILLE, permille);
        return g.call(verb, a, who);
    }

    @Test void aDimAboveTheUsersLightIsClampedToIt() throws Exception {
        Map<String, Object> r = call(A, "dim", 1200);
        assertThat(hal.calls).containsExactly("user", "dim 800").inOrder();
        assertThat(r.get(CoreProtocol.KEY_CLAMPED)).isEqualTo(true);
        assertThat(r.get(CoreProtocol.KEY_PERMILLE)).isEqualTo(800);
        assertThat(g.heldDim()).isFalse();                     // at the user's light nothing is held
        assertThat(marks.owed(LightGovernor.DIM)).isFalse();
    }

    @Test void aDimBelowTheFloorIsClampedToTheFloor() throws Exception {
        LightGovernor floor = new LightGovernor(hal, new LightGovernor.Limits(120, 1000, 80, 40, 1500, 2000), marks,
                () -> now[0], events);
        Map<String, Object> r = floor.call("dim", Map.of(CoreProtocol.KEY_PERMILLE, -50), A);
        assertThat(r.get(CoreProtocol.KEY_PERMILLE)).isEqualTo(120);
        assertThat(r.get(CoreProtocol.KEY_CLAMPED)).isEqualTo(true);
        assertThat(hal.calls).containsExactly("user", "dim 120").inOrder();
        assertThat(floor.heldDim()).isTrue();
        assertThat(marks.owed(LightGovernor.DIM)).isTrue();    // marked before the write
    }

    @Test void aDimInsideTheLimitsIsWrittenAsAsked() throws Exception {
        Map<String, Object> r = call(A, "dim", 300);
        assertThat(r.containsKey(CoreProtocol.KEY_CLAMPED)).isFalse();
        assertThat(hal.calls).containsExactly("user", "dim 300").inOrder();
        assertThat(g.heldDim()).isTrue();
    }

    @Test void dimsFasterThanTheWriteRateAreLimited() throws Exception {
        call(A, "dim", 300);
        now[0] += 79;
        Map<String, Object> r = call(A, "dim", 200);
        assertThat(r.get(CoreProtocol.KEY_LIMITED)).isEqualTo(true);
        assertThat(hal.calls).containsExactly("user", "dim 300").inOrder();
        now[0] += 1;
        call(A, "dim", 200);
        assertThat(hal.calls).containsExactly("user", "dim 300", "dim 200").inOrder();
    }

    @Test void theUsersLightIsReadAgainOnlyWhenStale() throws Exception {
        call(A, "dim", 300);
        now[0] += 1919;
        call(A, "dim", 250);
        now[0] += 81;
        hal.user = 600;
        call(A, "dim", 900);
        assertThat(hal.calls).containsExactly("user", "dim 300", "dim 250", "user", "dim 600").inOrder();
    }

    @Test void aDimRightAfterTheUserLoweredTheLightKeepsToHisNewLevel() throws Exception {
        call(A, "dim", 700);
        hal.user = 300;
        g.userChanged();
        now[0] += 80;
        Map<String, Object> r = call(A, "dim", 700);
        assertThat(r.get(CoreProtocol.KEY_PERMILLE)).isEqualTo(300);
        now[0] += 80;
        call(A, "dim", 200);
        assertThat(hal.calls).containsExactly("user", "dim 700", "user", "dim 300", "dim 200").inOrder();
    }

    @Test void aLevelWrittenDuringTheReadIsReadAgain() throws Exception {
        LightGovernor.Hal slow = new LightGovernor.Hal() {
            @Override public int user() {
                int before = hal.user();
                if (before == 800) {
                    hal.user = 300;
                    g.userChanged();
                }
                return before;
            }

            @Override public void dim(int p) throws Exception { hal.dim(p); }

            @Override public void back() { hal.back(); }

            @Override public void off() throws Exception { hal.off(); }

            @Override public void on() { hal.on(); }

            @Override public boolean userOff() { return hal.userOff(); }

            @Override public boolean paused() { return hal.paused(); }
        };
        g = new LightGovernor(slow, LIM, marks, () -> now[0], events);
        call(A, "dim", 700);
        now[0] += 80;
        assertThat(call(A, "dim", 700).get(CoreProtocol.KEY_PERMILLE)).isEqualTo(300);
    }

    @Test void anOffSoonAfterAnOnIsLimited() throws Exception {
        call(A, "off", null);
        call(A, "on", null);
        now[0] += 39;
        assertThat(call(A, "off", null).get(CoreProtocol.KEY_LIMITED)).isEqualTo(true);
        now[0] += 1;
        call(A, "off", null);
        assertThat(hal.calls).containsExactly("off", "on", "off").inOrder();
    }

    @Test void anotherModuleIsBusyAndOffWinsOverDim() throws Exception {
        call(A, "dim", 300);
        assertThat(call(B, "dim", 200).get(CoreProtocol.KEY_BUSY)).isEqualTo(true);
        call(B, "off", null);                                  // off has priority
        assertThat(call(A, "dim", 250).get(CoreProtocol.KEY_BUSY)).isEqualTo(true);
        assertThat(call(A, "off", null).get(CoreProtocol.KEY_BUSY)).isEqualTo(true);
        assertThat(hal.calls).containsExactly("user", "dim 300", "off").inOrder();
    }

    @Test void onAndBackOfAModuleThatHoldsNothingMakeNoCall() throws Exception {
        call(A, "on", null);
        call(A, "back", null);
        call(B, "dim", 300);
        call(A, "back", null);
        assertThat(hal.calls).containsExactly("user", "dim 300").inOrder();
    }

    @Test void theUsersOwnLightOffIsNeverOverridden() throws Exception {
        hal.userOff = true;
        assertThat(call(A, "off", null).get(CoreProtocol.KEY_USER_OFF)).isEqualTo(true);
        hal.userOff = false;
        call(A, "off", null);
        hal.userOff = true;
        call(A, "on", null);
        assertThat(hal.calls).containsExactly("off").inOrder();
        assertThat(marks.owed(LightGovernor.OFF)).isFalse();
    }

    @Test void killSwitchAModuleThatDiesGetsItsLightBackAtOnce() throws Exception {
        call(A, "dim", 300);
        call(B, "off", null);
        g.clientGone(A);
        assertThat(hal.calls).containsExactly("user", "dim 300", "off", "back").inOrder();
        g.clientGone(CoreCalls.Caller.of(10078, "org.lumen.module.b"));   // its removal: known by uid only
        assertThat(hal.calls).containsExactly("user", "dim 300", "off", "back", "on").inOrder();
        assertThat(marks.owed(LightGovernor.DIM)).isFalse();
        assertThat(marks.owed(LightGovernor.OFF)).isFalse();
        g.clientGone(A);
        assertThat(hal.calls).hasSize(5);                      // twice: nothing more
    }

    @Test void aSilentHolderLosesItsLeaseAFrameRenewsIt() throws Exception {
        call(A, "off", null);
        now[0] += 1400;
        g.renew(A);                                            // a good frame of A
        now[0] += 1400;
        g.tick();
        assertThat(hal.calls).containsExactly("off");
        now[0] += 101;
        g.tick();
        assertThat(hal.calls).containsExactly("off", "on").inOrder();
        call(B, "dim", 300);
        now[0] += 1501;
        g.tick();
        assertThat(hal.calls).containsExactly("off", "on", "user", "dim 300", "back").inOrder();
    }

    @Test void aSleepParksTheLightAndTheWakeGivesItBack() throws Exception {
        call(A, "off", null);
        call(B, "dim", 300);                                   // busy: off wins
        g.sleep();
        call(A, "on", null);                                   // the module ends at the sleep: nothing written
        g.clientGone(A);
        assertThat(hal.calls).containsExactly("off");
        assertThat(marks.owed(LightGovernor.OFF)).isTrue();
        g.wake();
        assertThat(hal.calls).containsExactly("off", "on").inOrder();
        g.wake();
        assertThat(hal.calls).hasSize(2);
    }

    @Test void aSourceChangeTakesEverythingBackAndTellsModules() throws Exception {
        call(A, "dim", 300);
        long seq = events.seq();
        g.release("source change");
        assertThat(hal.calls).containsExactly("user", "dim 300", "back").inOrder();
        assertThat(events.seq()).isEqualTo(seq + 1);
        g.release("source change");                            // nothing held: no call, no event
        assertThat(hal.calls).hasSize(3);
        assertThat(events.seq()).isEqualTo(seq + 1);
    }

    @Test void aRestartOfCoreGivesBackWhatTheMarksSay() throws Exception {
        marks.owe(LightGovernor.OFF, true);
        marks.owe(LightGovernor.DIM, true);
        g.restore(false);
        assertThat(hal.calls).containsExactly("on", "back").inOrder();
        g.restore(false);
        assertThat(hal.calls).hasSize(2);
        g.restore(true);                                       // the first start of a boot with the option on
        assertThat(hal.calls).containsExactly("on", "back", "on").inOrder();
    }

    @Test void aFailedWriteGivesTheLightBack() throws Exception {
        call(A, "dim", 300);
        hal.failDim = true;
        now[0] += 100;
        try {
            call(A, "dim", 200);
        } catch (IllegalStateException expected) {
            // the module learns it failed
        }
        assertThat(hal.calls).containsExactly("user", "dim 300", "back").inOrder();
        hal.failOff = true;
        try {
            call(B, "off", null);
        } catch (IllegalStateException expected) {
            // the module learns it failed
        }
        assertThat(hal.calls).containsExactly("user", "dim 300", "back", "on").inOrder();
        assertThat(g.heldOff()).isFalse();
    }

    @Test void theCrashHandlerGivesBackFirst() throws Exception {
        call(A, "off", null);
        List<String> next = new ArrayList<>();
        g.onCrash((t, e) -> next.add("system")).uncaughtException(Thread.currentThread(), new RuntimeException());
        assertThat(hal.calls).containsExactly("off", "on").inOrder();
        assertThat(next).containsExactly("system");
    }

    @Test void stateAndInfoAnswerTheLimits() throws Exception {
        call(A, "dim", 300);
        Map<String, Object> s = call(A, "state", null);
        assertThat(s.get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        assertThat(s.get(CoreProtocol.KEY_PAUSED)).isEqualTo(false);
        assertThat(call(B, "state", null).get(CoreProtocol.KEY_HELD)).isEqualTo(false);
        Map<String, Object> i = call(A, "info", null);
        assertThat(i).containsEntry("floor", "0");
        assertThat(i).containsEntry("write_ms", "80");
        assertThat(i).containsEntry("lease_ms", "1500");
        assertThat(g.call("nope", null, A)).isNull();
        assertThat(call(A, "user", null).get(CoreProtocol.KEY_USER)).isEqualTo(800);
    }
}
