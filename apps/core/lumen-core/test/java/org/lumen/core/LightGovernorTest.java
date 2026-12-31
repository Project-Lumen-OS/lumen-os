// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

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

    static class Hal implements LightGovernor.Hal {
        final List<String> calls = new ArrayList<>();
        int user = 800;
        String pause;
        boolean userOff, failUser, failDim, failOff, failOn, failBack, away;

        @Override public int user() throws Exception {
            if (failUser) throw new IllegalStateException("no answer");
            calls.add("user");
            return user;
        }

        @Override public void dim(int p) throws Exception {
            if (failDim) throw new IllegalStateException("refused");
            calls.add("dim " + p);
        }

        @Override public void back() throws Exception {
            if (away || failBack) throw new IllegalStateException("the vendor is away");
            calls.add("back");
        }

        @Override public void off() throws Exception {
            if (failOff) throw new IllegalStateException("refused");
            calls.add("off");
        }

        @Override public void on() throws Exception {
            if (away || failOn) throw new IllegalStateException("the vendor is away");
            calls.add("on");
        }

        @Override public boolean userOff() { return userOff; }

        @Override public String pause() { calls.add("pause"); return pause; }
    }

    static final class Marks implements LightGovernor.Journal {
        final Map<String, Boolean> m = new HashMap<>();
        int asked;

        @Override public boolean owed(String kind) {
            asked++;
            return m.getOrDefault(kind, false);
        }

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
            @Override public int user() throws Exception {
                int before = hal.user();
                if (before == 800) {
                    hal.user = 300;
                    g.userChanged();
                }
                return before;
            }

            @Override public void dim(int p) throws Exception { hal.dim(p); }

            @Override public void back() throws Exception { hal.back(); }

            @Override public void off() throws Exception { hal.off(); }

            @Override public void on() throws Exception { hal.on(); }

            @Override public boolean userOff() { return hal.userOff(); }

            @Override public String pause() { return hal.pause(); }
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

    /** A module dies while the vendor is away: nobody would switch the light on again, so Core asks until the vendor takes it. */
    @Test void aLightThatTheVendorDidNotTakeBackIsAskedForAgain() throws Exception {
        call(A, "dim", 300);
        call(A, "off", null);
        hal.away = true;
        hal.calls.clear();
        g.clientGone(A);
        g.tick();
        assertThat(hal.calls).isEmpty();
        assertThat(marks.owed(LightGovernor.OFF)).isTrue();
        hal.away = false;
        g.tick();
        assertThat(hal.calls).containsExactly("on", "back").inOrder();
        assertThat(marks.owed(LightGovernor.OFF) || marks.owed(LightGovernor.DIM)).isFalse();
        g.tick();
        assertThat(hal.calls).hasSize(2);                      // once
    }

    /** The vendor takes the level back and not the light itself: the screen would stay black until the next start. */
    @Test void aLightThatStaysOffWhileItsLevelCameBackIsAskedForAgain() throws Exception {
        call(A, "dim", 300);
        call(A, "off", null);
        hal.failOn = true;
        hal.calls.clear();
        g.clientGone(A);
        assertThat(hal.calls).containsExactly("back");
        hal.failOn = false;
        g.tick();
        assertThat(hal.calls).containsExactly("back", "on").inOrder();
        assertThat(marks.owed(LightGovernor.OFF)).isFalse();
    }

    /** The other way round, and over the light of another module: the picture would stay dark. */
    @Test void aLevelThatStaysLowWhileTheLightCameOnIsAskedForAgain() throws Exception {
        call(A, "dim", 300);
        call(B, "off", null);
        hal.failBack = true;
        g.clientGone(A);
        hal.calls.clear();
        call(B, "on", null);
        assertThat(hal.calls).containsExactly("on");
        hal.failBack = false;
        g.tick();
        assertThat(hal.calls).containsExactly("on", "back").inOrder();
        assertThat(marks.owed(LightGovernor.DIM)).isFalse();
    }

    /** The marks lie outside of the app, and the watchdog comes some times a second for as long as the projector is on. */
    @Test void theWatchdogReadsNoMarksWhileNothingIsOwed() throws Exception {
        call(A, "dim", 300);
        call(A, "off", null);
        call(A, "on", null);
        call(A, "back", null);
        marks.asked = 0;
        g.tick();
        g.tick();
        assertThat(marks.asked).isEqualTo(0);
    }

    /** What another module took meanwhile stays its own, and a sleep is no time for the light. */
    @Test void anOwedLightIsNotTakenFromTheNextHolder() throws Exception {
        call(A, "dim", 300);
        hal.away = true;
        g.clientGone(A);
        hal.away = false;
        now[0] += 100;
        call(B, "dim", 500);
        hal.calls.clear();
        g.tick();
        assertThat(hal.calls).isEmpty();
        assertThat(g.heldDim()).isTrue();
        hal.away = true;
        g.clientGone(B);
        hal.away = false;
        g.sleep();
        g.tick();
        assertThat(hal.calls).isEmpty();
        g.waking().run();
        assertThat(hal.calls).containsExactly("back");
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
        g.waking().run();
        assertThat(hal.calls).containsExactly("off", "on").inOrder();
        g.waking().run();
        assertThat(hal.calls).hasSize(2);
    }

    /** The projector sleeps on its main thread, while the vendor may take a second for the light of a module. */
    @Test void theMainThreadWaitsForNoCallToTheVendor() throws Exception {
        CountDownLatch inside = new CountDownLatch(1), release = new CountDownLatch(1);
        hal = new Hal() {
            @Override public void off() throws Exception {
                inside.countDown();
                release.await();
                super.off();
            }
        };
        g = new LightGovernor(hal, LIM, marks, () -> now[0], events);
        Map<String, Runnable> main = MainThreadWaits.actions();
        main.put("a wake", () -> g.waking());
        main.put("a new level of the user", g::userChanged);
        main.put("whether a module holds the light", () -> { if (g.heldOff() || g.heldDim()) g.full(); });
        main.put("a sleep", g::sleep);
        assertThat(MainThreadWaits.check(() -> {
            try {
                call(A, "off", null);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }, inside, release, main)).isEmpty();
        assertThat(hal.calls).containsExactly("off");
        assertThat(marks.owed(LightGovernor.OFF)).isTrue();    // parked by the sleep that came meanwhile
        g.waking().run();
        assertThat(hal.calls).containsExactly("off", "on").inOrder();
    }

    @Test void aDimWhoseProjectorFallsAsleepWhileItReadsTheLightWritesNothing() throws Exception {
        hal = new Hal() {
            @Override public int user() throws Exception {
                g.sleep();
                return super.user();
            }
        };
        g = new LightGovernor(hal, LIM, marks, () -> now[0], events);
        assertThat(call(A, "dim", 300).get(CoreProtocol.KEY_LIMITED)).isEqualTo(true);
        assertThat(g.lower(B, 200)).isFalse();
        assertThat(hal.calls).containsExactly("user");
        assertThat(g.heldDim()).isFalse();
        assertThat(marks.owed(LightGovernor.DIM)).isFalse();
    }

    /** The wake waits for the thread of the vendor. When the projector sleeps again before its turn, the light stays with that sleep. */
    @Test void aWakeThatComesLateEndsNoNewerSleep() throws Exception {
        call(A, "off", null);
        g.sleep();
        Runnable first = g.waking();
        g.sleep();
        first.run();
        assertThat(hal.calls).containsExactly("off");
        assertThat(call(B, "dim", 300).get(CoreProtocol.KEY_BUSY)).isEqualTo(true);
        g.waking().run();
        assertThat(hal.calls).containsExactly("off", "on").inOrder();
        assertThat(marks.owed(LightGovernor.OFF)).isFalse();
    }

    /** Android may say twice that it woke, and the second word may come out of the queue in the middle of the next night. */
    @Test void aSecondWordOfTheSameWakeEndsNoNewerSleep() throws Exception {
        g.sleep();
        Runnable first = g.waking(), second = g.waking();
        first.run();
        call(A, "off", null);
        g.sleep();
        second.run();
        assertThat(hal.calls).containsExactly("off");
        g.waking().run();
        g.waking().run();                                      // awake already, and it stays awake
        assertThat(hal.calls).containsExactly("off", "on").inOrder();
        assertThat(call(B, "dim", 300).get(CoreProtocol.KEY_PERMILLE)).isEqualTo(300);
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
        assertThat(s).doesNotContainKey(CoreProtocol.KEY_REASON);
        hal.pause = CoreProtocol.LIGHT_IRIS;
        assertThat(call(A, "state", null)).containsAtLeast(CoreProtocol.KEY_PAUSED, true, CoreProtocol.KEY_REASON, CoreProtocol.LIGHT_IRIS);
        assertThat(call(B, "state", null).get(CoreProtocol.KEY_HELD)).isEqualTo(false);
        Map<String, Object> i = call(A, "info", null);
        assertThat(i).containsEntry("floor", "0");
        assertThat(i).containsEntry("write_ms", "80");
        assertThat(i).containsEntry("lease_ms", "1500");
        assertThat(g.call("nope", null, A)).isNull();
        assertThat(call(A, "user", null).get(CoreProtocol.KEY_USER)).isEqualTo(800);
    }

    @Test void aModuleGivesItsDimBackItself() throws Exception {
        call(A, "dim", 300);
        call(A, "back", null);
        assertThat(hal.calls).containsExactly("user", "dim 300", "back").inOrder();
        assertThat(g.heldDim()).isFalse();
        assertThat(marks.owed(LightGovernor.DIM)).isFalse();
        call(A, "dim", 200);                                   // the pace is between two dims, not after a back
        assertThat(hal.calls).containsExactly("user", "dim 300", "back", "dim 200").inOrder();
    }

    /** Back at the user's own light a module holds nothing: a restart of Core has nothing to give back. */
    @Test void aDimUpToTheUsersLightEndsTheDim() throws Exception {
        call(A, "dim", 300);
        now[0] += 80;
        call(A, "dim", 800);
        assertThat(g.heldDim()).isFalse();
        assertThat(marks.owed(LightGovernor.DIM)).isFalse();
        now[0] += 80;
        assertThat(call(B, "dim", 300).get(CoreProtocol.KEY_PERMILLE)).isEqualTo(300);     // free for the next module
    }

    /** The lowest light a user can choose is a level like any other: it is read, kept, and a module stays at it. */
    @Test void aUserAtTheLowestLight() throws Exception {
        call(A, "dim", 300);
        hal.user = 0;
        g.userChanged();
        now[0] += 80;
        Map<String, Object> r = call(A, "dim", 300);
        assertThat(r.get(CoreProtocol.KEY_PERMILLE)).isEqualTo(0);
        assertThat(r.get(CoreProtocol.KEY_CLAMPED)).isEqualTo(true);
        now[0] += 80;
        call(A, "dim", 300);
        assertThat(hal.calls).containsExactly("user", "dim 300", "user", "dim 0", "dim 0").inOrder();
    }

    /** The clock of a projector starts at 0, and so do the limits of what a module does there. */
    @Test void theLimitsHoldFromTheFirstMoment() throws Exception {
        now[0] = 0;
        call(A, "dim", 300);
        call(B, "off", null);
        call(B, "on", null);
        now[0] = 30;
        assertThat(call(A, "dim", 200).get(CoreProtocol.KEY_LIMITED)).isEqualTo(true);
        assertThat(call(B, "off", null).get(CoreProtocol.KEY_LIMITED)).isEqualTo(true);
        assertThat(hal.calls).containsExactly("user", "dim 300", "off", "on").inOrder();
    }

    @Test void aDimmedLightSleepsAndComesBackWithTheWake() throws Exception {
        call(A, "dim", 300);
        g.sleep();
        now[0] += 80;
        assertThat(call(A, "dim", 200).get(CoreProtocol.KEY_LIMITED)).isEqualTo(true);     // the standby owns the light
        assertThat(hal.calls).containsExactly("user", "dim 300").inOrder();
        g.waking().run();
        assertThat(hal.calls).containsExactly("user", "dim 300", "back").inOrder();
        assertThat(marks.owed(LightGovernor.DIM)).isFalse();
        call(A, "dim", 200);                                   // and the module may act again
        assertThat(g.heldDim()).isTrue();
    }

    /** A lease ends after its time, not at it, and a frame renews that of a dim as well. */
    @Test void theLeaseOfADim() throws Exception {
        call(A, "dim", 300);
        now[0] += 1000;
        g.renew(A);
        now[0] += 1500;
        g.tick();
        assertThat(g.heldDim()).isTrue();
        g.renew(B);                                            // another module's frame is none of A's
        now[0] += 1;
        g.tick();
        assertThat(hal.calls).containsExactly("user", "dim 300", "back").inOrder();
    }

    @Test void theLeaseOfAnOff() throws Exception {
        call(A, "off", null);
        now[0] += 1500;
        g.tick();
        assertThat(g.heldOff()).isTrue();
        now[0] += 1;
        g.tick();
        assertThat(hal.calls).containsExactly("off", "on").inOrder();
    }

    @Test void theLevelMayComeAsALong() throws Exception {
        assertThat(call(A, "dim", 300L).get(CoreProtocol.KEY_PERMILLE)).isEqualTo(300);
        now[0] += 80;
        assertThat(call(A, "dim", Long.MIN_VALUE).get(CoreProtocol.KEY_PERMILLE)).isEqualTo(0);
        now[0] += 80;
        assertThat(call(A, "dim", Long.MAX_VALUE).get(CoreProtocol.KEY_PERMILLE)).isEqualTo(800);
    }

    @Test void aDimWithoutALevelIsNoDim() {
        for (Object none : new Object[] {null, "300", 300.0}) assertThrows(IllegalArgumentException.class, () -> call(A, "dim", none));
        assertThrows(IllegalArgumentException.class, () -> g.call("dim", null, A));
        assertThat(hal.calls).isEmpty();
        assertThat(g.heldDim()).isFalse();
    }

    @Test void aLightThatCannotBeReadIsNotShown() {
        hal.failUser = true;
        assertThat(g.shown()).isEqualTo(-1);
    }

    @Test
    public void theLightTheHudShowsIsReadNeverWritten() throws Exception {
        now[0] = 0;
        assertThat(g.full()).isEqualTo(1000);
        assertThat(g.shown()).isEqualTo(800);                // the user's own light, a read
        assertThat(hal.calls).containsExactly("user");
        Map<String, Object> dim = new HashMap<>();
        dim.put(CoreProtocol.KEY_PERMILLE, 420);
        g.call("dim", dim, A);
        assertThat(g.shown()).isEqualTo(420);                // a module's dim
        g.call("back", new HashMap<>(), A);
        g.call("off", new HashMap<>(), B);
        assertThat(g.shown()).isEqualTo(0);                  // a module holds it off
        hal.calls.clear();
        g.shown();
        assertThat(hal.calls).doesNotContain("dim 0");       // the HUD never writes the light
        g.call("on", new HashMap<>(), B);
        hal.user = -1;
        now[0] += 60_000;                                    // the cached user light is old: read again, unreadable
        LightGovernor fresh = new LightGovernor(hal, LIM, new Marks(), () -> now[0],
                new CoreEvents());
        assertThat(fresh.shown()).isEqualTo(-1);
    }
}
