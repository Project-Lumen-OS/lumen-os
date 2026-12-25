// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.function.Predicate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.menu.KeystoneStep;
import org.lumen.projector.geometry.CornerSession.State;
import org.lumen.projector.geometry.CornerSession.Why;

/** The four corners against a projector that keeps them, refuses places, loses calls or puts the corners elsewhere. */
public final class CornerSessionTest {
    private static final int W = 1000, H = 500;
    private static final int ONE_AXIS = 6;

    private final List<String> sent = new ArrayList<>(), heard = new ArrayList<>();
    private final Deque<CardVendor.Job<CornersIo>> queue = new ArrayDeque<>();
    private boolean up = true;

    private Corners holds = corners(0, 0, W - 1, 0, W - 1, H - 1, 0, H - 1);
    private Predicate<Corners> good = c -> true;
    private boolean deaf, fullKnown = true, anywhere, readsBack, opens = true, lost;
    private int rule;
    private String badCorners;
    private Corners afterReset = corners(0, 0, W - 1, 0, W - 1, H - 1, 0, H - 1);

    private static Corners corners(int... xy) {
        Corners c = new Corners(W, H, W - 1, H - 1);
        for (int i = 0; i < 4; i++) c.set(i, xy[2 * i], xy[2 * i + 1]);
        return c;
    }

    private static String text(Corners c) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 4; i++) s.append(i == 0 ? "" : " ").append(c.x(i)).append(',').append(c.y(i));
        return s.toString();
    }

    private final CornersIo io = new CornersIo() {
        @Override public int refusal() { return rule; }

        @Override public boolean open(String who) {
            sent.add("open");
            return opens;
        }

        @Override public Corners read() throws Exception {
            sent.add("read");
            if (badCorners != null) throw new IllegalStateException(badCorners);
            if (lost) throw new IOException("lost");
            return holds.copy();
        }

        @Override public boolean check(Corners c) {
            sent.add("check " + text(c));
            return good.test(c);
        }

        @Override public int apply(Corners c) throws Exception {
            sent.add("apply " + text(c));
            if (lost) throw new IOException("lost");
            if (!deaf) holds = c.copy();
            return 0;
        }

        @Override public String reset() {
            sent.add("reset");
            holds = afterReset;
            return "reset";
        }

        @Override public Corners full() { return fullKnown ? corners(0, 0, W - 1, 0, W - 1, H - 1, 0, H - 1) : null; }

        @Override public KeystoneStep step() { return new KeystoneStep(ONE_AXIS, ONE_AXIS); }

        @Override public boolean startsAnywhere() { return anywhere; }

        @Override public boolean readsBack() { return readsBack; }

        @Override public void firstKey() { sent.add("first key"); }

        @Override public void prepare() { sent.add("prepare"); }

        @Override public void moved(boolean full) { sent.add(full ? "whole picture" : "moved"); }

        @Override public void finish(boolean saved) { sent.add("finish " + saved); }

        @Override public boolean close(String who, boolean moved) {
            sent.add("close");
            return true;
        }

        @Override public boolean badReply(Throwable t) { return t instanceof IllegalStateException; }
    };

    private final CardVendor<CornersIo> vendor = new CardVendor<CornersIo>() {
        @Override public boolean ready() { return up; }

        @Override public boolean run(Job<CornersIo> job) { return up && queue.add(job); }
    };

    private final CornerSession session = new CornerSession(vendor, new CornerSession.Card() {
        @Override public void changed() { }

        @Override public void refused(Why why, int text) { heard.add("refused " + (why == null ? text : why)); }

        @Override public void failed(Why why) { heard.add("failed " + why); }

        @Override public void resetFirst(Why why) { heard.add("reset first " + why); }

        @Override public void limit() { heard.add("limit"); }

        @Override public void reset() { heard.add("reset"); }

        @Override public void saved() { heard.add("saved"); }
    }, () -> 1, ms -> { }, line -> { });

    /** The vendor's thread does what is waiting. */
    private void work() {
        for (CardVendor.Job<CornersIo> j; (j = queue.poll()) != null; ) {
            try {
                j.run(io);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }
    }

    private List<String> sent() {
        List<String> out = new ArrayList<>(sent);
        sent.clear();
        return out;
    }

    /** The places that went out. */
    private List<String> applied() {
        List<String> out = new ArrayList<>();
        for (String s : sent()) if (s.startsWith("apply ")) out.add(s.substring(6));
        return out;
    }

    private void open() {
        assertThat(session.start()).isTrue();
        work();
    }

    private void ready() {
        open();
        assertThat(session.state()).isEqualTo(State.READY);
        sent.clear();
    }

    private void press(Way way) {
        session.move(way, 0);
        work();
    }

    private float[] target(int corner) {
        float[] x = new float[4], y = new float[4];
        assertThat(session.target(x, y)).isTrue();
        return new float[] {x[corner], y[corner]};
    }

    private void close() {
        session.close(() -> heard.add("left"));
        work();
    }

    @AfterEach
    void nothingRuns() { GeometryOwner.keystone(() -> false); }

    @Test
    void theVendorIsReadAndNothingMovesBeforeAKey() {
        open();
        assertThat(sent()).containsExactly("open", "read", "check 0,0 999,0 999,499 0,499").inOrder();
        assertThat(session.state()).isEqualTo(State.READY);
        close();
        assertThat(sent()).containsExactly("finish false", "close").inOrder();
        assertThat(heard).containsExactly("left");
    }

    @Test
    void aPressMovesTheChosenCornerAndTheFirstOneIsReadBack() {
        ready();
        press(Way.RIGHT);
        assertThat(sent()).containsExactly("check 6,0 999,0 999,499 0,499", "prepare", "apply 6,0 999,0 999,499 0,499", "read", "moved").inOrder();
        session.nextCorner();
        press(Way.DOWN);
        assertThat(sent()).containsExactly("check 6,0 999,6 999,499 0,499", "apply 6,0 999,6 999,499 0,499").inOrder();
        close();
        assertThat(sent()).containsExactly("finish true", "read", "close").inOrder();
        assertThat(heard).containsExactly("saved", "left").inOrder();
    }

    /** The projector takes 0.4 s for new corners, a held key repeats twenty times in a second. */
    @Test
    void keysThatComeWhileTheProjectorIsBusyGoOutAsOnePlace() {
        ready();
        for (int i = 0; i < 3; i++) session.move(Way.RIGHT, 0);
        session.move(Way.DOWN, 0);
        work();
        assertThat(applied()).containsExactly("18,6 999,0 999,499 0,499");
    }

    @Test
    void aHeldKeyDoesNotRunAheadOfThePicture() {
        ready();
        for (int repeat = 0; repeat < 60; repeat++) session.move(Way.RIGHT, repeat);
        assertThat(target(Corners.TL)[0]).isEqualTo(24f * ONE_AXIS);
        assertThat(CornerSession.lead(1)).isEqualTo(8f);
        for (int i = 0; i < 5; i++) session.move(Way.RIGHT, 0);                    // single presses always count
        assertThat(target(Corners.TL)[0]).isEqualTo(29f * ONE_AXIS);
        session.move(Way.RIGHT, 60);
        assertThat(target(Corners.TL)[0]).isEqualTo(29f * ONE_AXIS);               // and a held key never takes them back
    }

    @Test
    void atTheEndOfThePanelNothingIsSent() {
        ready();
        assertThat(session.move(Way.LEFT, 0)).isFalse();
        assertThat(session.move(Way.UP, 3)).isFalse();
        work();
        assertThat(sent()).isEmpty();
        assertThat(session.move(Way.RIGHT, 0)).isTrue();
    }

    @Test
    void aPlaceThatTheCheckRefusesGoesBackToThePicture() {
        good = c -> c.x(Corners.TL) < 10;
        ready();
        press(Way.RIGHT);
        press(Way.RIGHT);
        assertThat(applied()).containsExactly("6,0 999,0 999,499 0,499");
        assertThat(heard).containsExactly("limit");
        assertThat(target(Corners.TL)[0]).isEqualTo(6f);
    }

    @Test
    void aNewerMoveIsNotTakenBackWithARefusedOne() {
        good = c -> {
            boolean ok = c.x(Corners.TL) != 6;
            if (!ok) session.move(Way.RIGHT, 0);                                  // the user goes on while the vendor looks at the place
            return ok;
        };
        ready();
        press(Way.RIGHT);
        assertThat(applied()).containsExactly("12,0 999,0 999,499 0,499");
        assertThat(target(Corners.TL)[0]).isEqualTo(12f);
    }

    @Test
    void betweenTwoGoodPlacesOnOneLineTheCheckIsNotAskedAgain() {
        ready();
        for (int i = 0; i < 3; i++) press(Way.RIGHT);
        sent.clear();
        press(Way.LEFT);
        assertThat(sent()).containsExactly("apply 12,0 999,0 999,499 0,499");
        press(Way.DOWN);
        assertThat(sent().get(0)).isEqualTo("check 12,6 999,0 999,499 0,499");
    }

    /** The upper left corner to the right of the upper right one is no picture: the vendor is not even asked. */
    @Test
    void cornersThatCrossDoNotGoOut() {
        holds = corners(980, 0, 990, 0, 999, 499, 0, 499);
        ready();
        press(Way.RIGHT);
        press(Way.RIGHT);
        assertThat(applied()).containsExactly("986,0 990,0 999,499 0,499");
        assertThat(heard).containsExactly("limit");
    }

    @Test
    void aVendorThatDoesNotTakeTheFirstCornersGetsTheOldOnesAndNothingIsSaved() {
        deaf = true;
        ready();
        for (int i = 0; i < 3; i++) session.move(Way.RIGHT, 0);
        work();
        assertThat(sent()).containsExactly("check 18,0 999,0 999,499 0,499", "prepare", "apply 18,0 999,0 999,499 0,499", "read", "read", "read",
                "check 0,0 999,0 999,499 0,499", "apply 0,0 999,0 999,499 0,499").inOrder();
        assertThat(heard).containsExactly("refused NOT_APPLIED");
        press(Way.RIGHT);
        close();
        assertThat(sent()).containsExactly("finish false", "close").inOrder();
        assertThat(heard).doesNotContain("saved");
    }

    @Test
    void cornersBeyondTheKeysWaitForTheReset() {
        holds = corners(400, 0, 600, 0, 999, 499, 0, 499);
        good = c -> c.x(Corners.TR) - c.x(Corners.TL) >= 500;
        open();
        assertThat(heard).containsExactly("reset first OUT_OF_REACH");
        assertThat(session.state()).isEqualTo(State.RESET_FIRST);
        press(Way.LEFT);
        assertThat(applied()).isEmpty();
        session.reset();
        work();
        assertThat(sent()).containsExactly("reset", "read", "whole picture").inOrder();
        press(Way.RIGHT);
        assertThat(applied()).containsExactly("6,0 999,0 999,499 0,499");
    }

    /** The stock of the MT9681 projectors lets a corner go from such a place, if the next one is good. */
    @Test
    void whereTheStockStartsAnywhereTheyMove() {
        anywhere = true;
        holds = corners(400, 0, 600, 0, 999, 499, 0, 499);
        good = c -> c.x(Corners.TL) < 400;
        ready();
        press(Way.LEFT);
        assertThat(applied()).containsExactly("394,0 600,0 999,499 0,499");
    }

    @Test
    void aCheckThatRefusesEvenTheWholePictureIsNotBelieved() {
        good = c -> false;
        open();
        assertThat(heard).containsExactly("refused CHECK_REFUSES");
    }

    @Test
    void aResetThatDoesNotReachTheWholePictureSendsItAsCorners() {
        afterReset = corners(50, 0, 999, 0, 999, 499, 0, 499);
        ready();
        session.reset();
        work();
        assertThat(sent()).containsExactly("reset", "read", "read", "read", "check 0,0 999,0 999,499 0,499", "prepare", "apply 0,0 999,0 999,499 0,499", "read",
                "whole picture").inOrder();
        assertThat(heard).containsExactly("reset");
    }

    @Test
    void whereNobodyKnowsTheWholePictureTheResetIsWhatTheVendorReports() {
        fullKnown = false;
        afterReset = corners(1, 1, 998, 1, 998, 498, 1, 498);
        ready();
        session.reset();
        work();
        assertThat(sent()).containsExactly("reset", "read", "read", "read", "whole picture").inOrder();
        assertThat(target(Corners.BR)).isEqualTo(new float[] {998, 498});
        close();
        assertThat(heard).containsExactly("reset", "saved", "left").inOrder();
    }

    @Test
    void noMoveGoesOutBetweenTheKeyAndTheReset() {
        ready();
        session.reset();
        session.move(Way.RIGHT, 0);
        work();
        assertThat(applied()).isEmpty();
        assertThat(target(Corners.TL)[0]).isEqualTo(0f);
    }

    @Test
    void cornersThatTheVendorPutsElsewhereCount() {
        readsBack = true;
        ready();
        press(Way.RIGHT);
        holds = corners(100, 0, 999, 0, 999, 499, 0, 499);
        good = c -> {
            deaf = true;                                                          // it takes the next ones as its own
            return true;
        };
        press(Way.RIGHT);
        assertThat(target(Corners.TL)[0]).isEqualTo(100f);
        deaf = false;
        good = c -> true;
        sent.clear();
        press(Way.RIGHT);
        assertThat(applied()).containsExactly("106,0 999,0 999,499 0,499");
    }

    @Test
    void anAutoKeystoneEndsTheSession() {
        ready();
        GeometryOwner.keystone(() -> true);
        press(Way.RIGHT);
        assertThat(applied()).isEmpty();
        assertThat(heard).containsExactly("refused KEYSTONE_RUNS");
        close();
        assertThat(sent()).containsExactly("finish false", "close").inOrder();
    }

    @Test
    void underAnAutoKeystoneTheVendorIsNotEvenAsked() {
        GeometryOwner.keystone(() -> true);
        open();
        assertThat(sent()).isEmpty();
        assertThat(heard).containsExactly("refused KEYSTONE_RUNS");
    }

    @Test
    void aRuleOfTheStockSaysItsOwnText() {
        rule = 77;
        open();
        close();
        assertThat(sent()).isEmpty();
        assertThat(heard).containsExactly("refused 77", "left").inOrder();
    }

    /** Nothing was opened, so nothing is closed: a vendor that was not told of the card gets no closing call. */
    @Test
    void anOpeningCallThatDoesNotArriveIsTheLastOne() {
        opens = false;
        open();
        close();
        assertThat(sent()).containsExactly("open");
        assertThat(heard).containsExactly("refused NO_ANSWER", "left").inOrder();
    }

    @Test
    void unreadableCornersSayWhatIsWrongWithThem() {
        badCorners = "186 corner out of range: x 4000 not in 0..3840";
        open();
        close();
        assertThat(sent()).containsExactly("open", "read", "finish false", "close").inOrder();
        assertThat(heard).containsExactly("refused OUTSIDE", "left").inOrder();
    }

    @Test
    void aMoveThatGotLostGoesBackAndTheCardStays() {
        ready();
        press(Way.RIGHT);
        lost = true;
        press(Way.RIGHT);
        assertThat(heard).containsExactly("failed NO_ANSWER");
        assertThat(target(Corners.TL)[0]).isEqualTo(6f);
        assertThat(session.state()).isEqualTo(State.READY);
    }

    /** What is on the card when BACK is pressed is what stays, also when the vendor was away for that last move. */
    @Test
    void theLastMoveIsSentBeforeTheEnd() {
        ready();
        up = false;
        session.move(Way.RIGHT, 0);
        up = true;
        close();
        assertThat(sent()).containsExactly("check 6,0 999,0 999,499 0,499", "prepare", "apply 6,0 999,0 999,499 0,499", "read", "moved", "finish true", "read",
                "close").inOrder();
        assertThat(heard).containsExactly("saved", "left").inOrder();
    }

    @Test
    void aCardThatClosedBeforeItsTurnSendsNothing() {
        session.start();
        close();
        assertThat(sent()).isEmpty();
        assertThat(heard).containsExactly("left");
        assertThat(session.state()).isEqualTo(State.OVER);
    }

    @Test
    void withoutAVendorTheEndDoesNotWait() {
        ready();
        up = false;
        close();
        assertThat(heard).containsExactly("left");
    }

    @Test
    void pixelStepsMoveBothAxesByOne() {
        session.togglePixelSteps();                                               // also before the vendor said how far its step is
        ready();
        assertThat(session.pixelSteps()).isTrue();
        session.move(Way.RIGHT, 0);
        session.move(Way.DOWN, 0);
        work();
        session.togglePixelSteps();
        press(Way.RIGHT);
        assertThat(applied()).containsExactly("1,1 999,0 999,499 0,499", "7,1 999,0 999,499 0,499").inOrder();
    }

    @Test
    void theFirstKeyIsToldOnce() {
        ready();
        session.key();
        session.key();
        work();
        assertThat(sent()).containsExactly("first key");
    }

    @Test
    void okGoesAroundThePicture() {
        List<Integer> seen = new ArrayList<>();
        session.nextCorner();                                                     // not yet
        ready();
        for (int i = 0; i < 5; i++) {
            seen.add(session.corner());
            session.nextCorner();
        }
        assertThat(seen).isEqualTo(Arrays.asList(Corners.TL, Corners.TR, Corners.BR, Corners.BL, Corners.TL));
    }
}
