// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.aipq.BlackFrame.PICTURE;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

/** A film with the option on: what the light hears, frame by frame. However it ends, the light of the user is there again. */
final class BlackFrameRunTest {
    /** The light, the capture and the clock of a projector. */
    private static final class Room implements BlackFrameRun.Frames, BlackFrameRun.Light, BlackFrameRun.Owed, BlackFrameRun.Clock, BlackFrameRun.Log {
        /** What the light and the capture heard, and the mark that the light is owed. */
        final List<String> heard = Collections.synchronizedList(new ArrayList<>()), log = Collections.synchronizedList(new ArrayList<>());
        final BlackFrameRun run;
        final BlackFrame rule;
        /** The next frame: its lit pixels, -1: no frame, -2: the capture breaks. */
        int frame = PICTURE;
        boolean opens = true, lampBreaks, onBreaks, userOff, owed, fadeBreaks, dimBreaks, backBreaks, closeBreaks;
        /** The light of the user, -1: it does not fade now. */
        int light = -1;
        boolean dims = true;
        volatile long now;
        /** The threads of the option, in a test that starts them. */
        Sleepers threads;
        /** The time that each capture takes, 0 when there is none left; and what holds up the call that is said behind it. */
        final Queue<Long> takes = new ConcurrentLinkedQueue<>();
        volatile CountDownLatch reached, holdsOff, holdsClose;

        Room(BlackFrame.Tuning t) {
            rule = new BlackFrame(t);
            run = new BlackFrameRun(rule, this, this, this, this, this);
        }

        Room() { this(BlackFrame.Tuning.DEFAULT); }

        @Override public boolean open() throws Exception {
            heard.add("open");
            if (frame == -2) throw new IllegalStateException("no service");
            return opens;
        }

        @Override public int next() {
            if (frame == -2) throw new IllegalStateException("process died");
            Long ms = takes.poll();
            if (ms != null) now += ms;
            return frame;
        }

        @Override public void close() {
            hang(holdsClose);
            heard.add("close");
            if (closeBreaks) throw new IllegalStateException("process died");
        }

        @Override public void off() {
            heard.add("off");
            hang(holdsOff);
            if (lampBreaks) throw new IllegalStateException("vendor");
        }

        /** A call of the vendor that does not come back before the test says so, and hears no interrupt. */
        private void hang(CountDownLatch until) {
            if (until == null) return;
            reached.countDown();
            while (true) {
                try {
                    until.await();
                    return;
                } catch (InterruptedException e) {
                    // it does not care
                }
            }
        }

        @Override public void on() {
            if (onBreaks) throw new IllegalStateException("vendor");
            heard.add("on");
        }

        @Override public boolean userOff() { return userOff; }
        @Override public int fadeFrom() {
            if (fadeBreaks) throw new IllegalStateException("vendor");
            return light;
        }

        @Override public boolean dim(int permille) {
            if (dimBreaks) throw new IllegalStateException("vendor");
            heard.add((dims ? "dim " : "no dim ") + permille);
            return dims;
        }

        @Override public void back() {
            heard.add("back");
            if (backBreaks) throw new IllegalStateException("vendor");
        }
        @Override public boolean owed() { return owed; }

        @Override public void owe(boolean off) {
            if (owed != off) heard.add(off ? "owed" : "paid");
            owed = off;
        }

        @Override public long now() { return now; }
        @Override public void sleep(long ms) throws InterruptedException { threads.sleep(ms); }
        @Override public void log(String line) { log.add(line); }

        /** So many frames with these lit pixels. */
        long shows(int lit, int frames) {
            frame = lit;
            long wait = 0;
            for (int i = 0; i < frames; i++) wait = run.step();
            return wait;
        }

        /** A frame at this moment. */
        void at(long time, int lit) {
            now = time;
            shows(lit, 1);
        }

        /** A picture, and then black until the light is off. */
        Room dark() {
            shows(PICTURE, 1);
            shows(0, 3);
            hears("open", "owed", "off");
            return this;
        }

        void hears(String... what) {
            assertThat(heard).containsExactlyElementsIn(what).inOrder();
            heard.clear();
        }

        /** The lines of a problem report since the last time. */
        void says(String... lines) {
            assertThat(log).containsExactlyElementsIn(lines).inOrder();
            log.clear();
        }
    }

    private final Room r = new Room();

    // ------------------------------------------------------------------ a film
    @Test
    void theLightGoesOffAndComesBack() {
        r.dark();
        assertThat(r.shows(0, 2)).isEqualTo(16);
        r.hears();
        r.shows(PICTURE, 1);
        r.hears("on", "paid");
    }

    /** A second one with the light off comes later than the mark, so that a crash in between is seen. */
    @Test
    void aSubtitleOnBlackBringsItBack() {
        r.dark();
        r.shows(223, 1);
        r.hears("on", "paid");
        r.shows(223, 9);
        r.hears();
        r.says();                                                                  // a film needs no lines
    }

    @Test
    void withoutACaptureItTriesAgainLater() {
        r.opens = false;
        assertThat(r.shows(0, 1)).isEqualTo(2000);
        assertThat(r.shows(-2, 1)).isEqualTo(2000);
        r.hears("open", "open");
        assertThat(r.log).containsExactly("black frame: no frame source: java.lang.IllegalStateException: no service");
        r.opens = true;
        r.dark();
    }

    /** A film with protection, or no film at all any more. */
    @Test
    void fiveLostFramesBringTheLightBack() {
        r.dark();
        assertThat(r.shows(-1, 4)).isEqualTo(16);
        r.hears();
        assertThat(r.shows(-2, 1)).isEqualTo(2000);
        r.hears("on", "paid", "close");
        r.says("black frame: capture: java.lang.IllegalStateException: process died", "black frame: 5 failed captures, the light back, again in 2000 ms",
                "black frame: light on (session end)");
        r.shows(0, 4);
        r.hears("open");                                                           // black, but no picture yet
        r.shows(-1, 4);
        r.shows(0, 1);
        r.shows(-1, 4);
        r.hears();
    }

    @Test
    void aLightThatFailsToGoOffIsSwitchedOn() {
        r.lampBreaks = true;
        r.shows(PICTURE, 1);
        r.shows(0, 9);
        r.hears("open", "owed", "off", "on", "paid");
        r.says("black frame: light off: java.lang.IllegalStateException: vendor", "black frame: light on (light off failed)");
    }

    @Test
    void aLightThatFailsToComeBackStaysOwed() {
        r.dark();
        r.onBreaks = true;
        r.shows(PICTURE, 1);
        r.hears();
        r.says("black frame: light on (picture): java.lang.IllegalStateException: vendor");
        assertThat(r.owed).isTrue();
        r.onBreaks = false;
        r.now += 1501;
        r.run.watch();
        r.hears("on", "paid");
    }

    /** The first call after a restart of the vendor's service gets lost and the film goes on: the light is asked for again, not with every frame. */
    @Test
    void aLightThatFailsToComeBackIsAskedForAgainInTheFilm() {
        r.dark();
        r.onBreaks = true;
        for (long at : new long[] {1_000, 1_100, 1_499}) r.at(at, PICTURE);
        r.says("black frame: light on (picture): java.lang.IllegalStateException: vendor");
        r.onBreaks = false;
        r.at(1_500, PICTURE);
        r.hears("on", "paid");
        r.at(2_500, PICTURE);
        r.hears();
    }

    /** The same with the light of a fade: it would stay at half of what the user has set. */
    @Test
    void aDimThatIsStillHeldIsGivenBackLater() {
        r.light = 1000;
        r.shows(PICTURE, 1);
        r.shows(0, 3);
        r.backBreaks = true;
        r.run.release("source change");
        r.hears("open", "dim 500", "back");
        r.at(499, PICTURE);
        r.hears();
        r.backBreaks = false;
        r.at(500, PICTURE);
        r.hears("back");
        r.at(1_500, PICTURE);
        r.hears();
    }

    // ------------------------------------------------------------------ the light that the user has switched off
    @Test
    void theUsersOwnOffIsNeverSwitchedOn() {
        r.dark();
        r.userOff = true;
        r.shows(PICTURE, 1);
        r.shows(0, 4);
        r.shows(PICTURE, 1);
        r.hears("paid");
        r.run.release("source change");
        r.run.stop(true);
        r.now += 10_000;
        r.run.watch();
        r.run.restore(true);
        r.hears();
        r.userOff = false;
        r.shows(0, 3);
        r.hears();
        r.shows(PICTURE, 1);
        r.shows(0, 3);
        r.hears("owed", "off");
    }

    @Test
    void anOwedLightUnderTheUsersOffIsHisAlone() {
        r.owed = r.userOff = true;
        r.run.restore();
        r.hears("paid");
    }

    // ------------------------------------------------------------------ every end
    @Test
    void switchedOffTheLightIsBackAtOnce() {
        r.dark();
        int old = r.run.session();
        r.run.stop(true);
        r.hears("on", "paid");
        for (int lit : new int[] {PICTURE, 0, 0, 0, 0}) {                          // the old loop has not noticed yet
            r.frame = lit;
            r.run.step(old);
        }
        r.hears();
        new Room().run.stop(true);
    }

    @Test
    void anotherSourceBeginsWithTheLightOn() {
        r.dark();
        r.run.release("source change");
        r.hears("on", "paid");
        r.shows(0, 4);
        r.run.release("source change");
        r.hears();
    }

    /** The standby has the light then, and the wake gives it back. */
    @Test
    void aSleepLeavesTheLightToTheWake() {
        r.dark();
        r.run.stop(false);
        r.hears();
        assertThat(r.owed).isTrue();
        r.run.restore();
        r.hears("on", "paid");
        r.run.restore();
        r.hears();
    }

    /** Nothing that was written down is left after a loss of power. */
    @Test
    void theFirstStartOfABootSwitchesItOnOnce() {
        r.run.restore(false);
        r.hears();
        r.run.restore(true);
        r.hears("on");
        r.owed = true;                                                             // the app alone was started again
        r.run.restore(false);
        r.hears("on", "paid");
    }

    @Test
    void aCrashOfTheAppBringsTheLightBackFirst() {
        r.dark();
        Thread.UncaughtExceptionHandler system = (t, e) -> r.heard.add(e.getMessage());
        r.run.onCrash(system).uncaughtException(Thread.currentThread(), new IllegalStateException("boom"));
        r.hears("on", "paid", "boom");
        r.run.onCrash(system).uncaughtException(Thread.currentThread(), new IllegalStateException("again"));
        r.hears("again");
        r.owed = true;
        r.run.onCrash(null).uncaughtException(Thread.currentThread(), new IllegalStateException("boom"));
        r.hears("on", "paid");
    }

    /** A capture that hangs shows no picture that could bring the light back. */
    @Test
    void withoutANewFrameTheLightIsBackAfterASecondAndAHalf() {
        r.dark();
        r.now = 1500;
        assertThat(r.run.watch()).isEqualTo(1);
        r.hears();
        r.now = 1501;
        assertThat(r.run.watch()).isEqualTo(1500);
        r.hears("on", "paid");
        assertThat(r.log).contains("black frame: no frame for 1501 ms, the light back");
        r.shows(0, 4);
        r.hears();
        r.shows(PICTURE, 1);
        r.shows(0, 3);
        r.hears("owed", "off");
        r.now += 1400;
        assertThat(r.run.watch()).isEqualTo(101);
        r.shows(-1, 2);                                                            // lost frames are none
        r.now += 101;
        r.run.watch();
        r.hears("on", "paid");
        r.now += 99_999;
        assertThat(r.run.watch()).isEqualTo(1500);
        r.hears();
    }

    /** The end of a session interrupts its thread, perhaps while it switches the light. */
    @Test
    void anInterruptIsNoReasonToLoseTheLight() {
        r.dark();
        Thread.currentThread().interrupt();
        r.run.release("session end");
        r.hears("on", "paid");
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        r.shows(PICTURE, 1);
        r.shows(0, 3);
        assertThat(Thread.interrupted()).isTrue();
        r.hears("owed", "off");
        assertThat(r.log.toString()).doesNotContain("held past");
    }

    @Test
    void aReportHasALineForEachHalfMinute() {
        r.now = 100_000;
        r.dark();
        r.at(129_999, 0);
        assertThat(r.log).isEmpty();
        r.at(130_000, PICTURE);
        r.at(160_000, 0);
        assertThat(r.log).containsExactly("black frame: 6 frames in 30000 ms, black 4, light off 1", "black frame: 1 frames in 30000 ms, black 1, light off 0").inOrder();
    }

    // ------------------------------------------------------------------ the fade
    private Room fading() {
        r.light = 1000;
        r.at(0, PICTURE);
        r.at(16, 0);
        r.at(32, 0);
        r.at(48, 0);
        r.hears("open", "dim 500");
        return r;
    }

    private void fadedOff() {
        fading();
        for (long t : new long[] {64, 100, 147, 148, 200, 248, 300}) r.at(t, 0);
        r.hears("dim 250", "dim 125");
        r.at(348, 0);
        r.hears("owed", "off");
    }

    @Test
    void itFadesToBlackAndUpAgain() {
        fadedOff();
        r.at(400, PICTURE);
        r.hears("on", "paid");
        r.at(450, PICTURE);
        r.at(499, PICTURE);
        r.hears();
        r.at(500, PICTURE);
        r.hears("dim 354");
        r.at(550, PICTURE);
        r.hears();
        r.at(600, PICTURE);
        r.hears("back");
        r.at(700, PICTURE);
        r.hears();
    }

    @Test
    void aPictureInTheFadeTurnsItRound() {
        r.light = 800;
        for (long t : new long[] {0, 16, 32, 48, 148}) r.at(t, t == 0 ? PICTURE : 0);
        r.at(160, PICTURE);
        r.at(260, PICTURE);
        r.at(360, PICTURE);
        r.hears("open", "dim 400", "dim 200", "dim 400", "back");
    }

    @Test
    void blackAgainWhileItRisesFadesFromThere() {
        fadedOff();
        r.at(400, PICTURE);
        r.at(500, PICTURE);
        r.hears("on", "paid", "dim 354");
        r.at(510, 0);
        r.at(520, 0);
        r.at(530, 0);
        r.at(630, 0);
        r.at(730, 0);
        r.at(830, 0);
        r.hears("dim 177", "dim 88", "dim 44", "owed", "off");
    }

    /** Another option holds the light, or the light has no levels now: HDR, 3D, games, the dynamic black of the vendor. */
    @Test
    void aLightThatDoesNotFadeIsSwitched() {
        r.light = 1000;
        r.dims = false;
        for (long t : new long[] {0, 16, 32, 48}) r.at(t, t == 0 ? PICTURE : 0);
        r.at(64, PICTURE);
        r.hears("open", "no dim 500", "owed", "off", "on", "paid");
        r.dims = true;
        for (int light : new int[] {-1, 0}) {
            r.light = light;
            r.shows(0, 3);
            r.shows(PICTURE, 1);
            r.hears("owed", "off", "on", "paid");
        }
        Room hard = new Room(BlackFrame.Tuning.parse(List.of("fade_out_ms 0", "fade_in_ms 0"), null));
        hard.light = 1000;
        hard.dark();
        hard.shows(PICTURE, 1);
        hard.hears("on", "paid");
    }

    @Test
    void withoutARiseTheUsersLightIsThereAtOnce() {
        Room fast = new Room(BlackFrame.Tuning.parse(List.of("fade_in_ms 0"), null));
        fast.light = 1000;
        for (long t : new long[] {0, 16, 32, 48, 148, 248, 348}) fast.at(t, t == 0 ? PICTURE : 0);
        fast.heard.clear();
        fast.at(400, PICTURE);
        fast.hears("on", "paid", "back");
    }

    /** Whatever ends the session in the middle of a fade, the light is that of the user again. */
    @Test
    void everyEndGivesAFadedLightBack() {
        fading().run.stop(true);
        r.hears("back");
        fadesOnceMore();
        r.userOff = true;
        r.at(r.now + 16, 0);
        r.hears("back");
    }

    /** The same fade once more, in a session that is open already. */
    private void fadesOnceMore() {
        long t = r.now + 1000;
        r.at(t, PICTURE);
        r.at(t + 16, 0);
        r.at(t + 32, 0);
        r.at(t + 48, 0);
        r.hears("dim 500");
    }

    @Test
    void anotherSourceAndAHungCaptureEndARise() {
        fadedOff();
        r.at(400, PICTURE);
        r.hears("on", "paid");
        r.run.release("source change");
        r.hears("back");
        fadesOnceMore();
        long t = r.now;
        r.at(t + 10, PICTURE);
        r.hears();
        r.now = t + 10 + 1501;
        r.run.watch();
        r.hears("back");
    }

    /** The capture hangs before the light is off: it was never switched, so only the dim goes. */
    @Test
    void aCaptureThatHangsInAFadeGivesTheLightBack() {
        fading();
        r.now += 1501;
        assertThat(r.run.watch()).isEqualTo(1500);
        r.hears("back");
        r.says("black frame: no frame for 1501 ms, the light back", "black frame: light on (watchdog)");
    }

    /** The lowest light has no half: 0 is a level that is held as any other one. */
    @Test
    void aLightNearlyOutFadesToo() {
        r.light = 1;
        for (long t : new long[] {0, 16, 32, 48}) r.at(t, t == 0 ? PICTURE : 0);
        r.at(64, PICTURE);
        r.hears("open", "dim 0", "back");
        r.light = 2;
        for (long t : new long[] {80, 96, 112, 212, 312, 412}) r.at(t, 0);
        r.hears("dim 1", "dim 0", "dim 0", "owed", "off");
    }

    /** That level is given back later too, when the light did not hear it. */
    @Test
    void aLightNearlyOutIsGivenBackLater() {
        r.light = 1;
        for (long t : new long[] {0, 16, 32, 48}) r.at(t, t == 0 ? PICTURE : 0);
        r.backBreaks = true;
        r.at(64, PICTURE);
        r.hears("open", "dim 0", "back");
        r.backBreaks = false;
        r.at(563, PICTURE);
        r.hears();
        r.at(564, PICTURE);
        r.hears("back");
    }

    @Test
    void aFadeThatFailsIsASwitch() {
        r.light = 1000;
        r.fadeBreaks = true;
        r.dark();
        r.shows(PICTURE, 1);
        r.fadeBreaks = false;
        r.dimBreaks = true;
        r.shows(0, 3);
        r.shows(PICTURE, 1);
        r.hears("on", "paid", "owed", "off", "on", "paid");
        r.dimBreaks = false;
        r.backBreaks = true;
        r.shows(0, 3);
        r.run.release("source change");
        r.hears("dim 500", "back");
        r.says("black frame: fade: java.lang.IllegalStateException: vendor", "black frame: fade step: java.lang.IllegalStateException: vendor",
                "black frame: light on (source change)", "black frame: light back: java.lang.IllegalStateException: vendor");
    }

    /** A family that says nothing about a fade has none, and one that only names its light is switched. */
    @Test
    void aFamilyWithoutAFade() throws Exception {
        BlackFrameRun.Light plain = new BlackFrameRun.Light() {
            @Override public void off() {}
            @Override public void on() {}
            @Override public boolean userOff() { return false; }
        };
        assertThat(plain.fadeFrom()).isLessThan(0);
        assertThat(plain.dim(500)).isFalse();
        plain.back();
    }

    @Test
    void aCaptureThatBreaksAtItsEndIsOver() {
        r.shows(PICTURE, 1);
        r.closeBreaks = true;
        r.shows(-1, 5);
        r.hears("open", "close");
        assertThat(r.log).contains("black frame: close: java.lang.IllegalStateException: process died");
        r.shows(PICTURE, 1);
        r.hears("open");
    }

    // ------------------------------------------------------------------ two threads at the light
    /** Whoever has switched the light lets go of it. */
    @Test
    void theNextOneFindsTheLightFree() throws Exception {
        r.run.lockMs = 1;
        r.dark();
        Sleepers.elsewhere(() -> r.run.release("source change"));
        r.run.release("source change");
        Sleepers.elsewhere(() -> r.run.restore(true));
        r.run.restore(true);
        Sleepers.elsewhere(() -> r.shows(PICTURE, 1));
        r.hears("on", "paid", "on", "on");
        r.says("black frame: light on (source change)", "black frame: light on (boot)", "black frame: light on (boot)");
    }

    /** The light goes off in a call that hangs: the one that brings it back waits for it, also when it is interrupted, but not for ever. */
    @Test
    void aCallThatHangsKeepsTheLightForAWhile() throws Exception {
        for (long patience : new long[] {600_000, 1}) {
            Room room = new Room();
            room.run.lockMs = patience;
            room.reached = new CountDownLatch(1);
            room.holdsOff = new CountDownLatch(1);
            room.shows(PICTURE, 1);
            Thread film = new Thread(() -> room.shows(0, 3));
            film.start();
            assertThat(room.reached.await(60, TimeUnit.SECONDS)).isTrue();
            boolean[] stillMarked = new boolean[1];
            Thread user = new Thread(() -> {
                room.run.release("option off");
                stillMarked[0] = Thread.currentThread().isInterrupted();
            });
            List<Throwable> failed = Collections.synchronizedList(new ArrayList<>());
            user.setUncaughtExceptionHandler((t, e) -> failed.add(e));
            user.start();
            if (patience > 1) {
                assertThat(Sleepers.waits(user)).isTrue();
                user.interrupt();
                Thread.sleep(1);
                assertThat(Sleepers.waits(user)).isTrue();
                room.hears("open", "owed", "off");
                room.holdsOff.countDown();
                Sleepers.ended(user);
                assertThat(stillMarked[0]).isTrue();
                room.hears("on", "paid");
                room.says("black frame: light on (option off)");
            } else {
                Sleepers.ended(user);
                room.hears("open", "owed", "off", "on", "paid");
                String held = "black frame: the light lock is held past 1 ms, going on without it";
                room.says(held, held, "black frame: light on (option off)");
                room.holdsOff.countDown();
            }
            Sleepers.ended(film);
            assertThat(failed).isEmpty();
        }
    }

    // ------------------------------------------------------------------ on its own threads
    private static final String CAPTURE = "lumen-black-frame", WATCH = "lumen-black-frame-watch";

    /** A capture for each 16 ms, however long it takes, and a look at the light when a second and a half without one could be over. */
    @Test
    void itsThreadsSleepBetweenTheFrames() throws Exception {
        Sleepers s = r.threads = new Sleepers();
        r.now = 5_000;
        r.run.start();
        assertThat(s.sleepOf(CAPTURE)).isEqualTo(16);
        assertThat(s.sleepOf(WATCH)).isEqualTo(1501);
        r.takes.add(6L);
        assertThat(s.next(CAPTURE)).isEqualTo(10);
        r.takes.addAll(List.of(16L, 40L, 1L));                                     // two that leave no time to sleep
        assertThat(s.next(CAPTURE)).isEqualTo(15);
        r.frame = 0;
        for (int i = 0; i < 3; i++) assertThat(s.next(CAPTURE)).isEqualTo(16);
        r.hears("open", "owed", "off");
        r.now += 1501;                                                             // the next frame does not come
        assertThat(s.next(WATCH)).isEqualTo(1500);
        r.hears("on", "paid");
        r.run.stop(true);
        Sleepers.ended(s.thread(CAPTURE));
        Sleepers.ended(s.thread(WATCH));
        r.hears("close");
        r.says("black frame: start, level video_black (black 16, noise 222 px up to 64), frames 3, 640x360 at point 9, watchdog 1500 ms",
                "black frame: no frame for 1501 ms, the light back", "black frame: light on (watchdog)", "black frame: stop");
    }

    /** The option off and on again: the session before gives its light back and closes first, and no step of it counts any more. */
    @Test
    void aNewSessionWaitsForTheEndOfTheLastOne() throws Exception {
        Sleepers s = r.threads = new Sleepers();
        r.run.endMs = 600_000;
        r.run.start();
        s.sleepOf(CAPTURE);
        int first = r.run.session();
        Thread old = s.thread(CAPTURE);
        r.reached = new CountDownLatch(1);
        r.holdsClose = new CountDownLatch(1);
        r.run.stop(false);
        assertThat(r.reached.await(60, TimeUnit.SECONDS)).isTrue();
        Thread user = new Thread(r.run::start);
        user.start();
        assertThat(Sleepers.waits(user)).isTrue();
        r.hears("open");
        r.holdsClose.countDown();
        Sleepers.ended(user);
        Sleepers.ended(old);
        s.sleepOf(CAPTURE);
        r.hears("close", "open");
        assertThat(r.run.session()).isNotEqualTo(first);
        r.run.stop(false);
        Sleepers.ended(s.thread(CAPTURE));
    }

    /** Whoever is told to stop while it waits for that end starts it all the same, and keeps the mark. */
    @Test
    void anInterruptedStartIsAStart() throws Exception {
        Sleepers s = r.threads = new Sleepers();
        r.run.start();
        s.sleepOf(CAPTURE);
        Thread old = s.thread(CAPTURE);
        r.reached = new CountDownLatch(1);
        r.holdsClose = new CountDownLatch(1);
        r.run.stop(false);
        assertThat(r.reached.await(60, TimeUnit.SECONDS)).isTrue();
        Thread.currentThread().interrupt();
        r.run.start();
        assertThat(Thread.interrupted()).isTrue();
        assertThat(r.run.running()).isTrue();
        s.sleepOf(CAPTURE);
        r.holdsClose.countDown();
        Sleepers.ended(old);
        r.run.stop(false);
        Sleepers.ended(s.thread(CAPTURE));
    }

    /** The app starts it, the capture runs by itself, and the option goes off while the light is out. */
    @Test
    void itRunsByItselfUntilItIsStopped() throws Exception {
        CountDownLatch dark = new CountDownLatch(1), closed = new CountDownLatch(1);
        List<String> heard = Collections.synchronizedList(new ArrayList<>());
        BlackFrameRun.Frames frames = new BlackFrameRun.Frames() {
            private int n;
            @Override public boolean open() { return true; }
            @Override public int next() { return n++ == 0 ? PICTURE : 0; }
            @Override public void close() { closed.countDown(); }
        };
        BlackFrameRun.Light light = new BlackFrameRun.Light() {
            @Override public void off() {
                heard.add("off");
                dark.countDown();
            }
            @Override public void on() { heard.add("on"); }
            @Override public boolean userOff() { return false; }
        };
        BlackFrameRun.Clock clock = new BlackFrameRun.Clock() {
            @Override public long now() { return System.nanoTime() / 1_000_000; }
            @Override public void sleep(long ms) throws InterruptedException { Thread.sleep(ms); }
        };
        Room marks = new Room();
        BlackFrameRun run = new BlackFrameRun(new BlackFrame(null), frames, light, marks, clock, line -> { });
        assertThat(run.running()).isFalse();
        run.start();
        run.start();                                                               // twice is once
        assertThat(run.running()).isTrue();
        assertThat(dark.await(60, TimeUnit.SECONDS)).isTrue();
        run.stop(true);
        assertThat(run.running()).isFalse();
        assertThat(marks.owed).isFalse();
        assertThat(heard).containsExactly("off", "on").inOrder();
        assertThat(closed.await(60, TimeUnit.SECONDS)).isTrue();
        assertThat(heard).hasSize(2);
    }
}
