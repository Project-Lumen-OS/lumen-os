// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

/** A film with Dynamic laser on: what the light is told, and that every end gives the user's own light back. */
final class DynamicLightRunTest {
    private static final DynamicLight.Tuning NORMAL = DynamicLight.Tuning.DEFAULT;
    private static final FrameStats NIGHT = FrameStats.flat(3, 10), DAY = FrameStats.flat(200, 10);

    /** The light, the capture and the clock of a projector. */
    private static class Room implements DynamicLightRun.Frames, DynamicLightRun.Light, DynamicLightRun.Journal, BlackFrameRun.Clock, BlackFrameRun.Log {
        final List<String> heard = Collections.synchronizedList(new ArrayList<>()), log = Collections.synchronizedList(new ArrayList<>());
        /** The levels that the light was set to, each with its time. */
        final List<int[]> levels = Collections.synchronizedList(new ArrayList<>());
        final DynamicLightRun run;
        FrameStats frame = NIGHT;
        /** The light of the user, -1: nobody knows. */
        int light = 700;
        boolean opens = true, openBreaks, breaks, paused, lampBreaks, backBreaks, lightBreaks;
        volatile boolean owed;
        volatile long now;
        /** When the light of the user was read, and whether it was ever owed. */
        final List<Long> read = Collections.synchronizedList(new ArrayList<>());
        volatile boolean everOwed;
        /** When the light was asked whether it is the user's. */
        final List<Long> asked = Collections.synchronizedList(new ArrayList<>());
        /** The threads of the option, in a test that starts them, and the time that each capture takes, 0 when there is none left. */
        Sleepers threads;
        final Queue<Long> takes = new ConcurrentLinkedQueue<>();

        Room(DynamicLight.Tuning t) { run = new DynamicLightRun(new DynamicLight(t, DynamicLight.Preset.DEEP), this, this, this, this, this); }

        @Override public boolean open() throws Exception {
            heard.add("open");
            if (openBreaks) throw new IllegalStateException("no service");
            return opens;
        }

        @Override public FrameStats next() throws Exception {
            if (breaks) throw new IllegalStateException("process died");
            Long ms = takes.poll();
            if (ms != null) now += ms;
            return frame;
        }

        @Override public void close() { heard.add("close"); }
        @Override public int user() {
            read.add(now);
            if (lightBreaks) throw new IllegalStateException("vendor");
            return light;
        }

        @Override public void set(int permille) {
            if (lampBreaks) throw new IllegalStateException("vendor");
            assertWithMessage("the mark comes before a darker light").that(owed || permille >= Math.min(1000, light)).isTrue();
            levels.add(new int[] {(int) now, permille});
        }

        @Override public void restore() {
            if (backBreaks) throw new IllegalStateException("vendor");
            heard.add("back");
        }

        @Override public boolean paused() {
            asked.add(now);
            return paused;
        }
        @Override public boolean owed() { return owed; }
        @Override public void owe(boolean dimmed) {
            owed = dimmed;
            everOwed |= dimmed;
        }
        @Override public long now() { return now; }
        @Override public void sleep(long ms) throws InterruptedException { threads.sleep(ms); }
        @Override public void log(String line) { log.add(line); }

        /** So many frames, each when it is due. */
        long shows(FrameStats f, int frames) {
            frame = f;
            long wait = 0;
            for (int i = 0; i < frames; i++) now += wait = run.step();
            return wait;
        }

        int level() { return levels.get(levels.size() - 1)[1]; }

        void hears(String... what) {
            assertThat(heard).containsExactlyElementsIn(what).inOrder();
            heard.clear();
        }

        /** The lines of a problem report since the last time. */
        void says(String... lines) {
            assertThat(log).containsExactlyElementsIn(lines).inOrder();
            log.clear();
        }

        /** The light is down in a dark scene. */
        Room dimmed() {
            shows(NIGHT, 40);
            hears("open");
            assertThat(level()).isLessThan(light);
            assertThat(owed).isTrue();
            return this;
        }
    }

    private final Room r = new Room(NORMAL);

    // ------------------------------------------------------------------ the light
    @Test
    void aNightIsDarkAndADayHasTheLightOfTheUser() {
        assertThat(r.dimmed().shows(NIGHT, 1)).isEqualTo(100);
        int night = r.level();
        assertThat(night).isWithin(4).of(700 * DynamicLight.target(DynamicLight.Preset.DEEP, NIGHT) / 1000);     // a smaller step is not worth a call
        r.shows(DAY, 60);
        assertThat(r.level()).isEqualTo(700);
        assertThat(r.owed).isFalse();
        for (int[] l : r.levels) assertThat(l[1]).isAtMost(700);
        r.hears();
    }

    /** A capture every 20 ms with a cut in each frame: the light is told at most ten times a second, and in a still scene once in a second. */
    @Test
    void theLightIsNotTalkedToAllTheTime() {
        Room fast = new Room(DynamicLight.Tuning.parse(List.of("frame_ms 20", "min_step 1"), null));
        for (int i = 0; i < 100; i++) fast.shows(i % 2 == 0 ? NIGHT : DAY, 1);
        assertThat(fast.levels.size()).isGreaterThan(5);
        for (int i = 1; i < fast.levels.size(); i++) assertThat(fast.levels.get(i)[0] - fast.levels.get(i - 1)[0]).isAtLeast(100);
        r.dimmed();
        int told = r.levels.size();
        r.shows(NIGHT, 40);
        assertThat(r.levels.size()).isAtMost(told + 5);
        for (int i = 2; i < told - 1; i++) {
            if (r.levels.get(i)[0] - r.levels.get(i - 1)[0] < 1_000) assertThat(Math.abs(r.levels.get(i)[1] - r.levels.get(i - 1)[1])).isAtLeast(4);
        }
    }

    /** The vendor sends a level of its own when the laser has become warmer. In a still scene nobody told the light the level of the scene again. */
    @Test
    void aLevelThatStaysIsToldOnceInASecond() {
        Room room = jumping(1000);
        room.shows(plain(51, 1), 1);
        room.levels.clear();
        room.shows(plain(51, 1), 35);
        assertThat(room.levels.stream().map(l -> l[0] - 1_000_100).toList()).containsExactly(1_000, 2_000, 3_000).inOrder();
        assertThat(told(room)).containsExactly(200, 200, 200);
        room.paused = true;
        room.shows(plain(51, 1), 5);
        assertThat(told(room)).isEmpty();                                          // never against a pause
        room.paused = false;
        room.shows(plain(255, 9), 2);
        room.levels.clear();
        room.shows(plain(255, 9), 35);
        assertThat(told(room)).isEmpty();                                          // the light of the user is his own
    }

    /** The lowest light that the lamp takes, but never more than the user has set. */
    @Test
    void theFloorOfTheLampHolds() {
        Room low = new Room(DynamicLight.Tuning.parse(List.of("floor 30"), null));
        low.light = 100;
        low.shows(FrameStats.flat(0, 10), 80);
        assertThat(low.level()).isEqualTo(30);
        Room lower = new Room(DynamicLight.Tuning.parse(List.of("floor 30"), null));
        lower.light = 20;
        lower.shows(FrameStats.flat(0, 10), 20);
        for (int[] l : lower.levels) assertThat(l[1]).isEqualTo(20);
        assertThat(lower.owed).isFalse();
    }

    @Test
    void aNewLightOfTheUserIsFollowed() {
        r.shows(DAY, 40);
        assertThat(r.level()).isEqualTo(700);
        r.light = 400;
        r.shows(DAY, 21);
        assertThat(r.level()).isEqualTo(400);
        r.light = 2000;                                                            // more than there is
        r.shows(DAY, 21);
        assertThat(r.level()).isEqualTo(1000);
    }

    @Test
    void aLightThatNobodyKnowsIsNotSet() {
        r.light = -1;
        assertThat(r.shows(NIGHT, 10)).isEqualTo(100);
        assertThat(r.levels).isEmpty();
        r.light = 700;
        r.shows(NIGHT, 40);
        r.light = -1;                                                              // the last answer counts
        r.shows(DAY, 60);
        assertThat(r.level()).isEqualTo(700);
    }

    /** A scene that shares nothing with one of another {@code kind}, for a strength that is as bright as the scene: 51 is a fifth. */
    private static FrameStats plain(int mean, int kind) {
        int[] h = new int[FrameStats.BINS];
        h[kind] = 1000;
        return new FrameStats(mean, 0, 0, 9, h, 1000);
    }

    /** A projector whose light jumps with each cut. */
    private static Room jumping(int light) {
        Room room = new Room(DynamicLight.Tuning.parse(List.of("cut_ms 0"), null));
        room.run.rule().preset(new DynamicLight.Preset("plain", 0, 1000, 100, 0));
        room.light = light;
        room.now = 1_000_000;
        room.shows(plain(255, 9), 1);
        return room;
    }

    private static List<Integer> told(Room room) {
        List<Integer> all = new ArrayList<>();
        for (int[] l : room.levels) all.add(l[1]);
        room.levels.clear();
        return all;
    }

    /** Four steps of the light are worth a call, three are not, and a call every tenth of a second is not too often. */
    @Test
    void theSmallestStepOfTheLight() {
        Room full = jumping(1000);
        full.shows(plain(51, 1), 1);
        full.shows(plain(52, 2), 1);
        full.shows(plain(51, 1), 1);
        assertThat(full.levels.get(1)[0] - full.levels.get(0)[0]).isEqualTo(100);
        assertThat(told(full)).containsExactly(1000, 200, 204, 200).inOrder();
        Room less = jumping(750);
        less.shows(plain(51, 1), 1);
        less.shows(plain(52, 2), 3);
        assertThat(told(less)).containsExactly(750, 150).inOrder();
        assertThat(less.everOwed).isTrue();
        Room day = jumping(700);
        day.shows(plain(255, 9), 40);
        assertThat(day.everOwed).isFalse();                                        // the user has all of his light
    }

    /** A new light of the user stands in the lamp as he has set it: the level of the scene is told again, also when it is the same one. */
    @Test
    void afterANewLightOfTheUserTheLevelIsToldAgain() {
        Room room = jumping(1000);
        room.shows(plain(0, 0), 10);
        assertThat(told(room)).containsExactly(1000, 0).inOrder();
        room.light = 900;
        room.shows(plain(0, 0), 30);
        assertThat(told(room)).containsExactly(0, 0, 0, 0);                        // at once for his new light, and in each second
        assertThat(room.read).containsExactly(1_000_000L, 1_002_000L, 1_004_000L).inOrder();       // every two seconds is enough
        room.light = 0;
        room.shows(plain(0, 0), 20);
        assertThat(told(room)).containsExactly(0, 0);
        assertThat(room.owed).isFalse();
        room.light = 900;
        room.shows(plain(0, 0), 20);
        assertThat(told(room)).containsExactly(0);
        assertThat(room.owed).isTrue();
    }

    /** With the light at its lowest there is nothing to take away, but it is known. */
    @Test
    void aLightOfNothingIsALight() {
        Room room = jumping(0);
        room.shows(DAY, 19);
        assertThat(told(room)).containsExactly(0);
        assertThat(room.read).hasSize(1);
        assertThat(room.everOwed).isFalse();
    }

    @Test
    void aLightThatCannotBeReadIsTheLastOne() {
        Room room = jumping(1000);
        room.lightBreaks = true;
        room.shows(plain(51, 1), 20);
        assertThat(told(room)).containsExactly(1000, 200, 200).inOrder();
        room.says("dynamic light: user light: java.lang.IllegalStateException: vendor");
    }

    // ------------------------------------------------------------------ HDR, 3D, games
    /** What else the option holds, the dynamic black of the vendor, goes with it. */
    @Test
    void inAPauseTheLightIsThatOfTheUser() {
        r.dimmed();
        r.paused = true;
        int told = r.levels.size();
        assertThat(r.shows(NIGHT, 1)).isEqualTo(1000);
        r.hears("close", "back");
        r.asked.clear();
        assertThat(r.shows(NIGHT, 5)).isEqualTo(1000);
        r.hears();                                                                 // no frame is captured for a film in HDR
        assertThat(r.asked).hasSize(5);
        assertThat(r.owed).isFalse();
        assertThat(r.levels).hasSize(told);
        assertThat(r.run.rule().level()).isEqualTo(1000);
        r.says("dynamic light: the user's light back (pause)");
        r.paused = false;
        r.shows(NIGHT, 40);
        assertThat(r.level()).isLessThan(300);
        r.hears("open");
    }

    /** It starts in HDR: whoever holds the dynamic black off while the rule acts would switch it off and on again for nothing. */
    @Test
    void aStartInAPauseCapturesNothing() {
        r.paused = true;
        r.shows(NIGHT, 3);
        r.hears();
        assertThat(r.levels).isEmpty();
        r.says();
    }

    /** The vendor's service starts again right when HDR begins: the light is told once more, not with every frame. */
    @Test
    void aLightThatDoesNotComeBackInAPauseIsToldAgain() {
        r.dimmed();
        r.paused = r.backBreaks = true;
        r.shows(NIGHT, 1);
        r.says("dynamic light: light back (pause): java.lang.IllegalStateException: vendor");
        r.hears("close");
        assertThat(r.owed).isTrue();
        r.backBreaks = false;
        long next = r.now;
        r.now = next - 501;
        r.shows(NIGHT, 1);
        r.hears();                                                                 // not half a second after the first time
        r.now = next - 500;
        r.shows(NIGHT, 1);
        r.hears("back");
        assertThat(r.owed).isFalse();
        r.shows(NIGHT, 6);
        r.hears();
    }

    /** No frame comes any more, and neither the end of the session nor the watchdog reached the light at first. */
    @Test
    void aLightThatDoesNotComeBackWithoutFramesIsToldAgain() {
        r.dimmed();
        long last = r.now - 100;
        r.backBreaks = true;
        assertThat(r.run.watchOnce(last + 1_500)).isFalse();
        r.breaks = true;
        r.shows(NIGHT, 5);
        assertThat(r.owed).isTrue();
        r.opens = r.backBreaks = false;
        r.heard.clear();
        r.shows(NIGHT, 1);
        r.hears("open", "back");
        assertThat(r.owed).isFalse();
        r.shows(NIGHT, 1);
        r.hears("open");
    }

    // ------------------------------------------------------------------ every end
    @Test
    void switchedOffTheLightIsBackAtOnce() {
        r.dimmed().run.stop(true);
        r.hears("back");
        assertThat(r.owed).isFalse();
        r.run.stop(true);
        r.hears();
    }

    @Test
    void aSleepLeavesTheLightToTheWake() {
        r.dimmed().run.stop(false);
        r.hears();
        r.run.restore();
        r.hears("back");
        r.run.restore();
        r.hears();
        assertThat(r.owed).isFalse();
    }

    @Test
    void fiveLostFramesBringTheLightBack() {
        r.dimmed();
        assertThat(r.shows(null, 4)).isEqualTo(100);
        r.hears();
        r.breaks = true;
        assertThat(r.shows(null, 1)).isEqualTo(2000);
        r.hears("close", "back");
        assertThat(r.run.rule().level()).isEqualTo(1000);
        r.says("dynamic light: capture: java.lang.IllegalStateException: process died", "dynamic light: 5 failed captures, the light back, again in 2000 ms",
                "dynamic light: the user's light back (end)");
        r.breaks = false;
        r.shows(NIGHT, 40);
        r.hears("open");
        r.shows(null, 4);
        r.shows(NIGHT, 1);
        r.shows(null, 4);
        r.hears();
    }

    @Test
    void withoutACaptureItTriesAgainLater() {
        r.opens = false;
        assertThat(r.shows(NIGHT, 2)).isEqualTo(2000);
        r.hears("open", "open");
        r.says();
        r.openBreaks = true;
        assertThat(r.shows(NIGHT, 1)).isEqualTo(2000);
        r.says("dynamic light: no frame source: java.lang.IllegalStateException: no service");
        assertThat(r.levels).isEmpty();
    }

    /** A capture that hangs leaves the light at the level of a scene that is over. */
    @Test
    void withoutANewFrameTheLightIsBackAfterASecondAndAHalf() {
        assertThat(r.run.watchOnce(9_999)).isFalse();
        r.dimmed();
        long last = r.now - 100;
        assertThat(r.run.watchOnce(last + 1_499)).isFalse();
        r.hears();
        assertThat(r.run.watchOnce(last + 1_500)).isTrue();
        r.hears("back");
        assertThat(r.owed).isFalse();
        assertThat(r.log).contains("dynamic light: the user's light back (no frame for 1500 ms)");
        r.owed = true;
        assertThat(r.run.watchOnce(last + 9_999)).isFalse();                       // once for each frame
        Room early = new Room(NORMAL);
        early.shows(NIGHT, 1);                                                     // the only frame came at 0
        early.owed = true;
        assertThat(early.run.watchOnce(1_500)).isTrue();
    }

    @Test
    void aCrashOfTheAppBringsTheLightBackFirst() {
        r.dimmed();
        Thread.UncaughtExceptionHandler system = (t, e) -> r.heard.add(e.getMessage());
        r.run.onCrash(system).uncaughtException(null, new RuntimeException("boom"));
        r.hears("back", "boom");
        assertThat(r.owed).isFalse();
        r.run.onCrash(system).uncaughtException(null, new RuntimeException("again"));
        r.hears("again");
        r.owed = r.backBreaks = true;
        r.run.onCrash(system).uncaughtException(null, new RuntimeException("boom"));
        r.hears("boom");
        r.run.onCrash(null).uncaughtException(null, new RuntimeException("boom"));
        r.hears();
    }

    @Test
    void aLightThatFailsIsGivenBack() {
        r.lampBreaks = true;
        r.shows(NIGHT, 1);
        r.hears("open", "back");
        r.says("dynamic light: set 700: java.lang.IllegalStateException: vendor", "dynamic light: the user's light back (set failed)");
        r.shows(NIGHT, 9);
        assertThat(r.owed).isFalse();
        r.lampBreaks = false;
        r.heard.clear();
        r.shows(NIGHT, 40);
        r.backBreaks = true;
        r.log.clear();
        r.run.stop(true);
        assertThat(r.owed).isTrue();                                               // for the next start
        r.says("dynamic light: light back (restore): java.lang.IllegalStateException: vendor");
        r.backBreaks = false;
        r.run.restore();
        r.hears("back");
    }

    // ------------------------------------------------------------------ on its own threads
    private static final String CAPTURE = "lumen-dynamic-light", WATCH = "lumen-dynamic-light-watch";

    /** A capture for each tenth of a second, however long it takes, and a look at the light three times in a second and a half. */
    @Test
    void itsThreadsSleepBetweenTheFrames() throws Exception {
        r.dimmed();
        r.run.restore();
        r.hears("back");
        Sleepers s = r.threads = new Sleepers();
        r.now = 50_000;
        Sleepers.elsewhere(r.run::start);
        assertThat(s.sleepOf(CAPTURE)).isEqualTo(100);
        assertThat(s.sleepOf(WATCH)).isEqualTo(500);
        assertThat(s.thread(WATCH).isDaemon()).isTrue();
        assertThat(r.run.rule().level()).isEqualTo(1000);                          // a new session begins with all of the light
        r.takes.add(30L);
        assertThat(s.next(CAPTURE)).isEqualTo(70);
        r.takes.addAll(List.of(100L, 250L, 1L));                                   // two that leave no time to sleep
        assertThat(s.next(CAPTURE)).isEqualTo(99);
        assertThat(r.owed).isTrue();
        assertThat(s.next(WATCH)).isEqualTo(500);
        r.hears();
        r.now += 1_500;                                                            // the next frame does not come
        assertThat(s.next(WATCH)).isEqualTo(500);
        r.hears("back");
        r.run.stop(true);
        Sleepers.ended(s.thread(CAPTURE));
        r.hears("close");
        r.says("dynamic light: the user's light back (restore)", "dynamic light: start, preset deep, floor 0, 320x180",
                "dynamic light: the user's light back (no frame for 1500 ms)", "dynamic light: stop");
    }

    /** The capture hangs, the option goes off and on again: when the old one comes back at last, its session is over. */
    @Test
    void aCaptureOfTheLastSessionDoesNotGoOn() throws Exception {
        CountDownLatch hangs = new CountDownLatch(1), over = new CountDownLatch(1);
        Thread[] old = new Thread[1];
        Room room = new Room(NORMAL) {
            @Override public FrameStats next() throws Exception {
                if (old[0] == null) old[0] = Thread.currentThread();
                if (old[0] != Thread.currentThread()) return super.next();
                hangs.countDown();
                while (true) {
                    try {
                        over.await();
                        return super.next();
                    } catch (InterruptedException e) {
                        // the vendor does not care
                    }
                }
            }
        };
        Sleepers s = room.threads = new Sleepers();
        room.run.start();
        assertThat(hangs.await(60, TimeUnit.SECONDS)).isTrue();
        room.run.stop(false);
        room.run.start();
        assertThat(s.sleepOf(CAPTURE)).isEqualTo(100);
        Thread now = s.thread(CAPTURE);
        over.countDown();
        s.sleepOf(CAPTURE);                                                        // it has not looked yet whether it is still wanted
        s.wake(CAPTURE);
        s.wake(CAPTURE);
        Sleepers.ended(old[0]);
        assertThat(room.run.running()).isTrue();
        room.run.stop(false);
        Sleepers.ended(now);
    }

    @Test
    void itActsWhileItRunsAndNothingPausesIt() throws Exception {
        CountDownLatch waits = new CountDownLatch(1), over = new CountDownLatch(1);
        Thread test = Thread.currentThread();
        Room room = new Room(NORMAL) {
            /** The thread of the session waits for its end: the test plays the frames. */
            @Override public boolean open() throws Exception {
                if (Thread.currentThread() != test) {
                    waits.countDown();
                    try {
                        Thread.sleep(Long.MAX_VALUE);
                    } finally {
                        Thread.currentThread().interrupt();
                        over.countDown();
                    }
                }
                return super.open();
            }

            @Override public void sleep(long ms) throws InterruptedException { Thread.sleep(Long.MAX_VALUE); }
        };
        assertThat(room.run.active()).isFalse();
        room.run.start();
        room.run.start();
        assertThat(waits.await(60, TimeUnit.SECONDS)).isTrue();
        assertThat(room.run.active()).isFalse();                                   // no frame yet
        room.shows(NIGHT, 20);
        assertThat(room.run.active()).isTrue();
        room.shows(null, 5);
        assertThat(room.run.active()).isFalse();                                   // a film that nobody may capture is not dimmed
        room.shows(NIGHT, 1);
        assertThat(room.run.active()).isTrue();
        room.paused = true;
        room.shows(NIGHT, 1);
        assertThat(room.run.active()).isFalse();
        assertThat(room.run.running()).isTrue();
        room.paused = false;
        room.shows(NIGHT, 1);
        assertThat(room.run.active()).isTrue();
        room.run.stop(true);
        assertThat(room.run.active()).isFalse();
        assertThat(room.run.running()).isFalse();
        assertThat(over.await(60, TimeUnit.SECONDS)).isTrue();
        room.run.start();
        assertThat(room.run.active()).isFalse();                                   // the next session knows nothing of this one
        room.run.stop(true);
    }

    /** The capture hangs in the vendor. The user switches the option off and has his light at once. */
    @Test
    void aCaptureThatHangsDoesNotKeepTheLight() throws Exception {
        CountDownLatch hangs = new CountDownLatch(1), over = new CountDownLatch(1);
        Room room = new Room(NORMAL) {
            @Override public FrameStats next() throws Exception {
                hangs.countDown();
                over.await(60, TimeUnit.SECONDS);
                return null;
            }

            @Override public void sleep(long ms) throws InterruptedException { Thread.sleep(ms); }
        };
        room.owed = true;
        room.run.start();
        assertThat(hangs.await(60, TimeUnit.SECONDS)).isTrue();
        room.run.stop(true);
        assertThat(room.owed).isFalse();
        assertThat(room.heard).contains("back");
        over.countDown();
    }
}
