// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.lumen.menu.ThreeDMode;

/** 3D from the pick to the end of its video, on a projector whose vendor keeps 3D for ever. */
final class StereoRunTest {
    private final Projector projector = new Projector();
    private final StereoRun run = new StereoRun(projector);

    /** A vendor that takes every mode, and a clock that the test turns. */
    private static final class Projector implements StereoRun.Unit {
        final List<String> log = new ArrayList<>();
        private final List<Runnable> steps = new ArrayList<>();
        private final List<Long> due = new ArrayList<>();
        ThreeDMode mode = ThreeDMode.OFF;
        String refusal;
        boolean video = true, takes = true, readable = true, broken;
        BooleanSupplier follows = () -> true;
        private long now;

        @Override public String ready(ThreeDMode want) { log.add("ready " + want.token); return refusal; }

        @Override public boolean send(ThreeDMode m) {
            log.add("send " + m.token);
            if (takes) mode = m;
            return takes;
        }

        @Override public void notTaken() { log.add("not taken"); }

        @Override public ThreeDMode read() { return readable ? mode : null; }

        @Override public boolean videoPlaying() {
            log.add("video?");
            if (broken) throw new IllegalStateException("no answer");
            return video;
        }

        @Override public void shown(ThreeDMode m) throws Exception {
            log.add("shown " + m.token);
            if (!follows.getAsBoolean()) throw new IllegalStateException("light");
        }

        @Override public void ended() { log.add("ended"); }

        @Override public void later(Runnable step, long ms) {
            steps.add(step);
            due.add(now + ms);
        }

        /** Everything due within {@code ms} runs; what was written down since the last look. */
        List<String> pass(long ms) {
            long end = now + ms;
            while (true) {
                int next = -1;
                for (int i = 0; i < due.size(); i++) if (due.get(i) <= end && (next < 0 || due.get(i) < due.get(next))) next = i;
                if (next < 0) break;
                now = due.remove(next);
                steps.remove(next).run();
            }
            now = end;
            return calls();
        }

        List<String> calls() {
            List<String> out = new ArrayList<>(log);
            log.clear();
            return out;
        }

        int waiting() { return steps.size(); }
    }

    /** The pick of a family's menu row: the mode goes out, and the row reads it back after the black frame. */
    private String pick(ThreeDMode m) throws Exception {
        String no = run.set(m);
        projector.pass(StereoRun.SETTLE_MS - 1);
        run.seen(projector.read());
        return no;
    }

    @Test
    void aRefusedModeSendsNothing() throws Exception {
        projector.refusal = "no video";
        assertThat(run.set(ThreeDMode.SBS)).isEqualTo("no video");
        assertThat(projector.calls()).containsExactly("ready sbs");
        assertThat(projector.waiting()).isEqualTo(0);
    }

    @Test
    void offIsNeverRefused() throws Exception {
        projector.refusal = "game";
        assertThat(run.set(ThreeDMode.OFF)).isNull();
        assertThat(projector.calls()).containsExactly("send off");
    }

    @Test
    void aModeTheVendorDoesNotTakePutsBackWhatWasSwitchedOffForIt() throws Exception {
        projector.takes = false;
        assertThat(run.set(ThreeDMode.TB)).isEqualTo(StereoRun.NOT_TAKEN);
        assertThat(projector.calls()).containsExactly("ready tb", "send tb", "not taken").inOrder();
        assertThat(run.set(ThreeDMode.OFF)).isEqualTo(StereoRun.NOT_TAKEN);
        assertThat(projector.calls()).containsExactly("send off");
    }

    @Test
    void theEndOfTheVideoEndsIt() throws Exception {
        assertThat(pick(ThreeDMode.SBS)).isNull();
        assertThat(projector.calls()).containsExactly("shown sbs");
        assertThat(projector.pass(StereoRun.WATCH_MS)).containsExactly("video?");
        projector.video = false;
        assertThat(projector.pass(StereoRun.WATCH_MS)).containsExactly("video?", "send off").inOrder();
        assertThat(projector.pass(StereoRun.SETTLE_MS)).containsExactly("shown off", "ended").inOrder();
        assertThat(projector.waiting()).isEqualTo(0);
    }

    @Test
    void theUsersOffEndsTheWatch() throws Exception {
        pick(ThreeDMode.SBS);
        pick(ThreeDMode.OFF);
        projector.calls();
        projector.video = false;
        assertThat(projector.pass(StereoRun.WATCH_MS)).isEmpty();
        assertThat(projector.waiting()).isEqualTo(0);
    }

    @Test
    void readsOfTheMenuDoNotMultiplyTheWatch() {
        projector.mode = ThreeDMode.TB_2D;
        run.seen(projector.read());
        run.seen(projector.read());
        assertThat(projector.waiting()).isEqualTo(1);
    }

    @Test
    void a3dThatTheVendorEndedIsToldToo() throws Exception {
        pick(ThreeDMode.SBS);
        projector.calls();
        projector.mode = ThreeDMode.OFF;                                    // another input
        assertThat(projector.pass(StereoRun.WATCH_MS)).containsExactly("shown off", "ended").inOrder();
        assertThat(projector.waiting()).isEqualTo(0);
    }

    @Test
    void anOffThatDidNotReachTheVendorIsSentAgain() throws Exception {
        pick(ThreeDMode.SBS);
        projector.calls();
        projector.video = projector.takes = false;
        assertThat(projector.pass(StereoRun.WATCH_MS)).containsExactly("video?", "send off").inOrder();
        projector.takes = true;
        assertThat(projector.pass(StereoRun.WATCH_MS)).containsExactly("video?", "send off").inOrder();
        assertThat(projector.pass(StereoRun.SETTLE_MS)).containsExactly("shown off", "ended").inOrder();
    }

    /** The picture would stay split for whoever comes home to the menus: a read that failed says nothing about it. */
    @Test
    void anUnreadModeIsNotTheEndOfIt() throws Exception {
        pick(ThreeDMode.SBS);
        projector.calls();
        projector.readable = projector.video = false;
        assertThat(projector.pass(StereoRun.WATCH_MS)).isEmpty();
        projector.readable = true;
        assertThat(projector.pass(StereoRun.WATCH_MS)).containsExactly("video?", "send off").inOrder();
    }

    @Test
    void aModeWhoseReadBackFailedIsWatched() throws Exception {
        run.set(ThreeDMode.SBS);
        run.seen(null);
        assertThat(projector.waiting()).isEqualTo(1);
    }

    /** The vendor reads 2D for a moment while it goes from one mode to the other. */
    @Test
    void theBlackFrameOfASwitchIsNotTheEndOf3d() throws Exception {
        pick(ThreeDMode.SBS);
        projector.pass(StereoRun.WATCH_MS - 2);
        run.set(ThreeDMode.TB);
        projector.mode = ThreeDMode.OFF;
        projector.calls();
        assertThat(projector.pass(2)).isEmpty();
        projector.mode = ThreeDMode.TB;
        run.seen(projector.read());
        assertThat(projector.pass(StereoRun.WATCH_MS)).containsExactly("shown tb", "video?").inOrder();
    }

    @Test
    void whatGoesBackWith3dIsTriedUntilItIsBack() throws Exception {
        pick(ThreeDMode.SBS);
        projector.calls();
        projector.follows = () -> false;
        projector.mode = ThreeDMode.OFF;
        assertThat(projector.pass(StereoRun.WATCH_MS)).containsExactly("shown off");
        projector.follows = () -> true;
        assertThat(projector.pass(StereoRun.WATCH_MS)).containsExactly("shown off", "ended").inOrder();
    }

    /** The menu closed in the middle of a switch, and nobody reads the mode back. */
    @Test
    void aSwitchThatNobodyReadsBackIsStillWatched() throws Exception {
        pick(ThreeDMode.SBS);
        run.set(ThreeDMode.TB);
        projector.calls();
        assertThat(projector.pass(StereoRun.WATCH_MS)).isEmpty();
        assertThat(projector.pass(StereoRun.WATCH_MS)).containsExactly("video?");
    }

    @Test
    void aPlayerThatCannotBeAskedIsNotTheEndOfItsVideo() throws Exception {
        pick(ThreeDMode.SBS);
        projector.calls();
        projector.broken = true;
        projector.video = false;
        assertThat(projector.pass(StereoRun.WATCH_MS)).containsExactly("video?");
        projector.broken = false;
        assertThat(projector.pass(StereoRun.WATCH_MS)).containsExactly("video?", "send off").inOrder();
    }
}
