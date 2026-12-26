// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/** What the vendor hears during a boot in place of the stock system, and when: without it, it never starts to look for people. */
final class HandshakeTest {
    /** A projector that starts: the services of the vendor, the boot animation and the user who enters the PIN. */
    private static final class Boot implements Handshake.Env {
        long now = 10_000, servicesAt, animationUntil = 25_000, unlockedAt = 40_000;
        /** Another vendor interface than the one the app knows. */
        boolean foreign;
        String id = "b1", pid = "453";
        /** What an older process of the same app has left. */
        final Map<String, String> stored = new HashMap<>();
        final List<String> heard = new ArrayList<>(), log = new ArrayList<>();
        /** How often a call gets lost, by the call. */
        final Map<String, Integer> lost = new HashMap<>();
        /** The calls that arrive and are answered with an error. */
        final TreeSet<String> badReply = new TreeSet<>();
        int state;

        private void call(String what) throws Exception {
            int n = lost.getOrDefault(what, 0);
            heard.add(now + " " + what + (n > 0 ? " lost" : ""));
            if (n > 0) {
                lost.put(what, n - 1);
                throw new IllegalStateException("process died");
            }
            if (badReply.contains(what)) throw new Handshake.Refused("bad reply");
        }

        @Override public boolean connect() { return now >= servicesAt && !foreign; }
        @Override public boolean refused() { return foreign && now >= servicesAt; }
        @Override public boolean bootanimRunning() { return now < animationUntil; }
        @Override public boolean userUnlocked() { return now >= unlockedAt; }
        @Override public long now() { return now; }
        @Override public void sleep(long ms) { now += ms; }
        @Override public String bootId() { return id; }
        @Override public String stored(String key) { return stored.get(key); }
        @Override public void store(String key, String value) { stored.put(key, value); }
        @Override public String vendorPid() { return pid; }
        @Override public void log(String msg) { log.add(msg); }

        @Override public int bootAnimState() throws Exception {
            call("33");
            return state;
        }

        @Override public void bootAnimRunning() throws Exception {
            call("32(1)");
            state = 1;
        }

        @Override public void systemUiReady() throws Exception { call("36(1)"); }

        @Override public boolean bootCompletedEarly() throws Exception {
            call("2(0)");
            return true;
        }

        @Override public void bootAnimStopped() throws Exception {
            call("32(2)");
            state = 2;
        }

        @Override public boolean bootCompletedLate() throws Exception {
            call("2(1)");
            return true;
        }

        void hears(String... calls) {
            assertThat(heard).containsExactlyElementsIn(calls).inOrder();
            heard.clear();
        }
    }

    private final Boot b = new Boot();
    private Handshake.Status s = new Handshake.Status();

    private boolean run() { return new Handshake(b, s).run(); }

    /** Android has ended the process and started it again. */
    private void again() {
        s = new Handshake.Status();
        run();
    }

    private Armed armed() { return Armed.of(b.now, Given.START, b.pid, s); }

    @Test
    void aBootTellsTheVendorWhatTheStockTells() {
        assertThat(run()).isTrue();
        b.hears("10000 33", "10000 32(1)", "10000 36(1)", "10000 2(0)", "25000 32(2)", "40000 2(1)", "40000 33");
        assertThat(b.log).containsExactly("32 setBootAnimState(1) -> ok", "36 setSystemUIState(1) -> ok", "2 goToBootCompleted(0) -> true", "boot animation stopped after 15000 ms",
                "32 setBootAnimState(2) -> ok", "user unlocked: true", "2 goToBootCompleted(1) -> true", "handshake done, 33 getBootAnimState -> 2").inOrder();
        assertThat(armed().toString()).isEqualTo("ARMED (boot signal 21 s after the vendor start, 33 -> 2)");
    }

    /** The vendor would take a second start for a new boot. */
    @Test
    void aNewProcessInTheSameBootSaysNothingAgain() {
        run();
        b.heard.clear();
        b.now = 300_000;
        again();
        b.hears("300000 33");
        assertThat(b.log).containsAtLeast("early phase already sent for this boot", "late phase already sent for this boot");
        assertThat(armed().toString()).isEqualTo("ARMED (boot signal 21 s after the vendor start, 33 -> 2)");
        b.pid = "999";
        assertThat(armed().cause).isEqualTo(BlankCause.RESTARTED);

        b.id = "b2";
        b.now = 10_000;
        b.state = 0;
        again();
        b.hears("10000 33", "10000 32(1)", "10000 36(1)", "10000 2(0)", "25000 32(2)", "40000 2(1)", "40000 33");
    }

    @Test
    void aBootWithoutANumberIsToldAgain() {
        b.id = null;
        run();
        assertThat(b.stored).isEmpty();
        b.heard.clear();
        again();
        b.hears("40000 36(1)", "40000 2(0)", "40000 32(2)", "40000 2(1)", "40000 33");
    }

    @Test
    void aRecordThatCannotBeReadProvesNothing() {
        b.stored.put(Handshake.K_EARLY, "b1");
        b.stored.put(Handshake.K_LATE, "b1;x;453");
        b.now = 300_000;
        run();
        b.hears("300000 33");
        assertThat(armed().cause).isEqualTo(BlankCause.LATE);
        b.stored.put(Handshake.K_LATE, "b1;25000");
        again();
        b.hears("300000 32(2)", "300000 2(1)", "300000 33");
    }

    @Test
    void whatIsOverIsNotSaid() {
        b.animationUntil = 0;
        run();
        b.hears("10000 36(1)", "10000 2(0)", "10000 32(2)", "40000 2(1)", "40000 33");
        assertThat(b.log.get(0)).isEqualTo("A skipped: boot animation not running");
    }

    /** Never "running" after "stopped". */
    @Test
    void aVendorThatKnowsTheEndIsNotToldTheBeginning() {
        b.state = 2;
        run();
        b.hears("10000 33", "10000 36(1)", "10000 2(0)", "25000 32(2)", "40000 2(1)", "40000 33");
    }

    // ------------------------------------------------------------------ waiting
    @Test
    void theServicesHaveTwoMinutesToStart() {
        b.animationUntil = b.unlockedAt = 0;
        b.servicesAt = 130_000;
        assertThat(run()).isTrue();
        assertThat(b.heard.get(0)).isEqualTo("130000 36(1)");
        assertThat(s.gaveUp).isFalse();
    }

    @Test
    void withoutServicesNobodyLooks() {
        b.servicesAt = Long.MAX_VALUE;
        assertThat(run()).isFalse();
        b.hears();
        assertThat(b.now).isEqualTo(130_500);
        assertThat(b.log).containsExactly("gmpf services not available after 120 s, giving up");
        assertThat(armed().cause).isEqualTo(BlankCause.NO_ANSWER);
    }

    /** Another interface stays another one, so the picture is covered at once. */
    @Test
    void anotherVendorIsNotWaitedFor() {
        b.foreign = true;
        b.servicesAt = 12_000;
        assertThat(run()).isFalse();
        b.hears();
        assertThat(b.now).isEqualTo(12_000);
        assertThat(b.log).containsExactly("gmpf services refused by the version/hash guard, giving up");
        assertThat(armed().notArmed()).isTrue();
        assertThat(armed().cause).isEqualTo(BlankCause.FIRMWARE);
    }

    /** The vendor waits 300 s: an animation that hangs must not take them all. */
    @Test
    void anAnimationThatHangsIsNotWaitedForForEver() {
        b.animationUntil = b.unlockedAt = Long.MAX_VALUE;
        run();
        b.hears("10000 33", "10000 32(1)", "10000 36(1)", "10000 2(0)", "190000 32(2)", "490000 2(1)", "490000 33");
        assertThat(b.log).containsAtLeast("boot animation still running after 180000 ms", "user unlocked: false").inOrder();
        assertThat(armed().armed()).isTrue();
    }

    // ------------------------------------------------------------------ lost calls
    @Test
    void aLostCallIsSentAgain() {
        b.lost.put("32(2)", 2);
        run();
        b.hears("10000 33", "10000 32(1)", "10000 36(1)", "10000 2(0)", "25000 32(2) lost", "25500 32(2) lost", "26000 32(2)", "40000 2(1)", "40000 33");
        assertThat(b.log).contains("32 setBootAnimState(2) failed (2/5): java.lang.IllegalStateException: process died");
        assertThat(armed().toString()).isEqualTo("ARMED (boot signal 22 s after the vendor start, 33 -> 2)");
    }

    @Test
    void aSignalThatIsLostFiveTimesIsLost() {
        b.animationUntil = b.unlockedAt = 0;
        b.lost.put("32(2)", 99);
        run();
        b.hears("10000 36(1)", "10000 2(0)", "10000 32(2) lost", "10500 32(2) lost", "11000 32(2) lost", "11500 32(2) lost", "12000 32(2) lost", "12000 2(1)", "12000 33");
        assertThat(s.stoppedAt).isEqualTo(-1);
        assertThat(armed().cause).isEqualTo(BlankCause.NO_ANSWER);
        b.lost.clear();
        again();                                                                   // nothing says that this boot has had it
        assertThat(b.heard.get(0)).endsWith(" 32(2)");
        assertThat(armed().armed()).isTrue();
    }

    /** Each part of the start is owed until it is delivered whole. */
    @Test
    void aPartThatWasLostIsOwedToTheNextProcess() {
        b.animationUntil = b.unlockedAt = 0;
        Map<String, String> next = Map.of("36(1)", "36(1) 2(0) 33", "2(0)", "36(1) 2(0) 33", "2(1)", "32(2) 2(1) 33");
        next.forEach((part, told) -> {
            b.stored.clear();
            b.lost.put(part, 5);
            again();
            b.heard.clear();
            again();
            assertThat(String.join(" ", b.heard).replaceAll("\\d{5} ", "")).isEqualTo(told);
        });
    }

    /** It has arrived, so a second one would be one too many. What the vendor says afterwards decides. */
    @Test
    void aCallThatIsAnsweredWithAnErrorIsNotSentAgain() {
        b.animationUntil = b.unlockedAt = 0;
        b.badReply.add("32(2)");
        run();
        b.hears("10000 36(1)", "10000 2(0)", "10000 32(2)", "10000 2(1)", "10000 33");
        assertThat(b.log).contains("32 setBootAnimState(2) delivered or refused, not repeated: bad reply");
        assertThat(armed().cause).isEqualTo(BlankCause.NOT_CONFIRMED);
    }

    // ------------------------------------------------------------------ the answer
    @Test
    void anAnswerThatIsLostIsAskedForAgain() {
        b.animationUntil = b.unlockedAt = 0;
        b.lost.put("33", 1);
        run();
        b.hears("10000 36(1)", "10000 2(0)", "10000 32(2)", "10000 2(1)", "10000 33 lost", "13000 33");
        assertThat(b.log).containsAtLeast("33 getBootAnimState failed: java.lang.IllegalStateException: process died", "33 getBootAnimState unreadable (1/5), reading again in 3000 ms").inOrder();
        assertThat(s.unreadable).isEqualTo(0);
        assertThat(s.seen).isTrue();
        assertThat(armed().armed()).isTrue();
    }

    @Test
    void anAnswerThatIsNoneIsAskedForFiveTimes() {
        b.animationUntil = b.unlockedAt = 0;
        run();
        b.heard.clear();
        b.state = -1;
        new Handshake(b, s).recheck();
        b.hears("10000 33", "13000 33", "16000 33", "19000 33", "22000 33");
        assertThat(b.log).containsAtLeast("33 getBootAnimState -> -1: no real value", "33 getBootAnimState unreadable 5 times in a row").inOrder();
        assertThat(armed().cause).isEqualTo(BlankCause.NO_ANSWER);
        new Handshake(b, s).recheck();                                             // from then on once in each look
        b.hears("22000 33");
        assertThat(armed().cause).isEqualTo(BlankCause.NO_ANSWER);
        b.state = 0;                                                               // a vendor that has started again
        new Handshake(b, s).recheck();
        assertThat(armed().cause).isEqualTo(BlankCause.NOT_CONFIRMED);
        b.state = 2;
        new Handshake(b, s).recheck();
        assertThat(armed().armed()).isTrue();
    }
}
