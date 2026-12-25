// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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
        boolean opens = true, breaks, paused, lampBreaks, backBreaks;
        volatile boolean owed;
        volatile long now;

        Room(DynamicLight.Tuning t) { run = new DynamicLightRun(new DynamicLight(t, DynamicLight.Preset.DEEP), this, this, this, this, this); }

        @Override public boolean open() throws Exception {
            heard.add("open");
            return opens;
        }

        @Override public FrameStats next() throws Exception {
            if (breaks) throw new IllegalStateException("process died");
            return frame;
        }

        @Override public void close() { heard.add("close"); }
        @Override public int user() { return light; }

        @Override public void set(int permille) {
            if (lampBreaks) throw new IllegalStateException("vendor");
            assertWithMessage("the mark comes before a darker light").that(owed || permille >= Math.min(1000, light)).isTrue();
            levels.add(new int[] {(int) now, permille});
        }

        @Override public void restore() {
            if (backBreaks) throw new IllegalStateException("vendor");
            heard.add("back");
        }

        @Override public boolean paused() { return paused; }
        @Override public boolean owed() { return owed; }
        @Override public void owe(boolean dimmed) { owed = dimmed; }
        @Override public long now() { return now; }
        @Override public void sleep(long ms) throws InterruptedException { now += ms; }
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

    /** A capture every 20 ms with a cut in each frame: the light is told at most ten times a second, and nothing twice. */
    @Test
    void theLightIsNotTalkedToAllTheTime() {
        Room fast = new Room(DynamicLight.Tuning.parse(List.of("frame_ms 20", "min_step 1"), null));
        for (int i = 0; i < 100; i++) fast.shows(i % 2 == 0 ? NIGHT : DAY, 1);
        assertThat(fast.levels.size()).isGreaterThan(5);
        for (int i = 1; i < fast.levels.size(); i++) assertThat(fast.levels.get(i)[0] - fast.levels.get(i - 1)[0]).isAtLeast(100);
        r.dimmed();
        int told = r.levels.size();
        r.shows(NIGHT, 40);
        assertThat(r.levels.size()).isAtMost(told + 1);
        for (int i = 2; i < told - 1; i++) assertThat(Math.abs(r.levels.get(i)[1] - r.levels.get(i - 1)[1])).isAtLeast(4);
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

    // ------------------------------------------------------------------ HDR, 3D, games
    /** What else the option holds, the dynamic black of the vendor, goes with it. */
    @Test
    void inAPauseTheLightIsThatOfTheUser() {
        r.dimmed();
        r.paused = true;
        int told = r.levels.size();
        assertThat(r.shows(NIGHT, 6)).isEqualTo(100);
        r.hears("back");
        assertThat(r.owed).isFalse();
        assertThat(r.levels).hasSize(told);
        assertThat(r.run.rule().level()).isEqualTo(1000);
        r.paused = false;
        r.shows(NIGHT, 40);
        assertThat(r.level()).isLessThan(300);
        r.hears();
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
        r.shows(NIGHT, 10);
        assertThat(r.heard).contains("back");
        assertThat(r.owed).isFalse();
        r.lampBreaks = false;
        r.heard.clear();
        r.shows(NIGHT, 40);
        r.backBreaks = true;
        r.run.stop(true);
        assertThat(r.owed).isTrue();                                               // for the next start
        r.backBreaks = false;
        r.run.restore();
        r.hears("back");
    }

    // ------------------------------------------------------------------ on its own threads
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
        assertThat(waits.await(20, TimeUnit.SECONDS)).isTrue();
        assertThat(room.run.active()).isTrue();
        room.shows(NIGHT, 20);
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
        assertThat(over.await(20, TimeUnit.SECONDS)).isTrue();
    }

    /** The capture hangs in the vendor. The user switches the option off and has his light at once. */
    @Test
    void aCaptureThatHangsDoesNotKeepTheLight() throws Exception {
        CountDownLatch hangs = new CountDownLatch(1), over = new CountDownLatch(1);
        Room room = new Room(NORMAL) {
            @Override public FrameStats next() throws Exception {
                hangs.countDown();
                over.await(20, TimeUnit.SECONDS);
                return null;
            }

            @Override public void sleep(long ms) throws InterruptedException { Thread.sleep(ms); }
        };
        room.owed = true;
        room.run.start();
        assertThat(hangs.await(20, TimeUnit.SECONDS)).isTrue();
        room.run.stop(true);
        assertThat(room.owed).isFalse();
        assertThat(room.heard).contains("back");
        over.countDown();
    }
}
