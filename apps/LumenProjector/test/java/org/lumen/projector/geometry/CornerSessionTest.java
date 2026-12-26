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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
    private boolean deaf, fullKnown = true, anywhere, readsBack, opens = true, closes = true, lost, noReset;
    /** The clock in ms, and how long the vendor takes for its check and for new corners. */
    private long clock = 1_000, checkTakes, applyTakes;
    private int drawn;
    private final List<Long> waited = new ArrayList<>();
    private final List<String> log = new ArrayList<>();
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
            if (holds == null) return null;
            if (badCorners != null) throw new IllegalStateException(badCorners);
            if (lost) throw new IOException("lost");
            return holds.copy();
        }

        @Override public boolean check(Corners c) {
            sent.add("check " + text(c));
            clock += checkTakes;
            return good.test(c);
        }

        @Override public int apply(Corners c) throws Exception {
            sent.add("apply " + text(c));
            clock += applyTakes;
            if (lost) throw new IOException("lost");
            if (!deaf) holds = c.copy();
            return 0;
        }

        @Override public String reset() throws Exception {
            sent.add("reset");
            if (lost) throw new IOException("lost");
            if (noReset) return null;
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
            return closes;
        }

        @Override public boolean badReply(Throwable t) { return t instanceof IllegalStateException; }
    };

    private final CardVendor<CornersIo> vendor = new CardVendor<CornersIo>() {
        @Override public boolean ready() { return up; }

        @Override public boolean run(Job<CornersIo> job) { return up && queue.add(job); }
    };

    private final CornerSession session = new CornerSession(vendor, new CornerSession.Card() {
        @Override public void changed() { drawn++; }

        @Override public void refused(Why why, int text) { heard.add("refused " + (why == null ? text : why)); }

        @Override public void failed(Why why) { heard.add("failed " + why); }

        @Override public void resetFirst(Why why) { heard.add("reset first " + why); }

        @Override public void limit() { heard.add("limit"); }

        @Override public void reset() { heard.add("reset"); }

        @Override public void saved() { heard.add("saved"); }
    }, () -> clock, waited::add, log::add);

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
        assertThat(session.move(Way.RIGHT, 60)).isTrue();                          // it waits, and is not at the end of the panel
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
        session.nextCorner();
        session.nextCorner();                                                     // the one below on the right
        assertThat(session.move(Way.RIGHT, 0)).isFalse();
        assertThat(session.move(Way.DOWN, 0)).isFalse();
        assertThat(session.move(Way.UP, 0)).isTrue();
        assertThat(session.move(Way.LEFT, 0)).isTrue();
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
        assertThat(waited).containsExactly(80L, 80L);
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
        assertThat(target(Corners.TL)[0]).isEqualTo(0f);                          // where the reset leads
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
        assertThat(waited).containsExactly(80L, 80L);
        close();
        assertThat(log.get(log.size() - 1)).endsWith("behind the key 0");         // no key sent them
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
        assertThat(session.move(Way.RIGHT, 0)).isTrue();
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
        assertThat(session.pixelSteps()).isFalse();
        session.togglePixelSteps();                                               // also before the vendor said how far its step is
        ready();
        assertThat(session.pixelSteps()).isTrue();
        assertThat(log.get(0)).isEqualTo("step one pixel");
        session.move(Way.RIGHT, 0);
        session.move(Way.DOWN, 0);
        work();
        session.togglePixelSteps();
        assertThat(log.get(log.size() - 1)).isEqualTo("step standard");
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

    // ------------------------------------------------------------------ what the card can ask
    @Test
    void beforeTheVendorAnswersTheCardKnowsNothing() {
        assertThat(session.shown()).isNull();
        assertThat(session.panelWidth()).isEqualTo(1);
        assertThat(session.panelHeight()).isEqualTo(1);
        assertThat(session.target(new float[4], new float[4])).isFalse();
        assertThat(session.move(Way.LEFT, 0)).isTrue();                           // no end of a panel that nobody knows
        ready();
        assertThat(text(session.shown())).isEqualTo("0,0 999,0 999,499 0,499");
        assertThat(session.panelWidth()).isEqualTo(W);
        assertThat(session.panelHeight()).isEqualTo(H);
        assertThat(drawn).isEqualTo(1);
    }

    @Test
    void withoutAVendorTheCardDoesNotStart() {
        up = false;
        assertThat(session.start()).isFalse();
    }

    @Test
    void everythingThatMovesIsDrawn() {
        good = c -> c.x(Corners.TL) < 10;
        ready();
        press(Way.RIGHT);
        assertThat(drawn).isEqualTo(2);
        press(Way.RIGHT);                                                         // refused: the corner goes back
        assertThat(drawn).isEqualTo(3);
        session.reset();
        work();
        assertThat(drawn).isEqualTo(4);
    }

    /** What a projector does that leaves a part of the interface out. */
    @Test
    void whatAnAdapterLeavesOutIsTheStock() {
        CornersIo bare = new CornersIo() {
            @Override public boolean open(String who) { return true; }
            @Override public Corners read() { return holds; }
            @Override public boolean check(Corners c) { return true; }
            @Override public int apply(Corners c) { return 0; }
            @Override public String reset() { return null; }
            @Override public boolean close(String who, boolean moved) { return true; }
            @Override public boolean badReply(Throwable t) { return false; }
        };
        KeystoneStep stock = KeystoneStep.stock(), step = bare.step();
        assertThat(new float[] {step.x(), step.y()}).isEqualTo(new float[] {stock.x(), stock.y()});
        assertThat(bare.startsAnywhere()).isFalse();
        assertThat(bare.readsBack()).isFalse();
        assertThat(vendor.closesIdle()).isTrue();
    }

    // ------------------------------------------------------------------ a held key
    /** The first repeats are as slow as single presses, and the picture has to be within reach behind them. */
    @ParameterizedTest
    @CsvSource({"1, 1", "3, 1", "4, 2", "9, 2", "10, 4", "19, 4", "20, 8", "39, 8", "40, 16"})
    void aHeldKeyGetsFaster(int repeat, int steps) {
        ready();
        session.move(Way.RIGHT, repeat);
        assertThat(target(Corners.TL)[0]).isEqualTo((float) steps * ONE_AXIS);
    }

    // ------------------------------------------------------------------ a vendor that goes and comes
    @Test
    void aKeyWhileTheVendorWasAwayGoesOutWithTheNextOne() {
        ready();
        up = false;
        session.move(Way.RIGHT, 0);
        session.reset();
        up = true;
        press(Way.RIGHT);
        assertThat(applied()).containsExactly("12,0 999,0 999,499 0,499");
        session.reset();
        work();
        assertThat(sent()).contains("reset");
    }

    @Test
    void anOpeningThatGetsLostSaysThatNobodyAnswers() {
        lost = true;
        open();
        assertThat(heard).containsExactly("refused NO_ANSWER");
        assertThat(log).containsExactly("refused: java.io.IOException: lost");
    }

    @Test
    void aVendorWithoutCornersIsSaidSo() {
        holds = null;
        open();
        assertThat(heard).containsExactly("refused NO_CORNERS");
        assertThat(log).containsExactly("refused: no corners");
    }

    @ParameterizedTest
    @CsvSource({"x 4000 not in 0..3840, OUTSIDE", "186 corner out of range, OUTSIDE", "reply too short, NO_CORNERS"})
    void anAnswerThatIsNoUseSaysWhy(String message, Why why) {
        badCorners = message;
        open();
        assertThat(heard).containsExactly("refused " + why);
    }

    // ------------------------------------------------------------------ the vendor's check
    /** The vendor said yes to the places on this line, and then no: whatever it thinks now, it is asked. */
    @Test
    void afterANoTheKnownPlacesAreAskedForToo() {
        good = c -> c.x(Corners.TL) <= 18;
        ready();
        for (int i = 0; i < 4; i++) press(Way.RIGHT);
        assertThat(heard).containsExactly("limit");
        sent.clear();
        press(Way.LEFT);
        assertThat(sent().get(0)).isEqualTo("check 12,0 999,0 999,499 0,499");
    }

    @Test
    void afterAResetTheKnownPlacesAreAskedForToo() {
        ready();
        for (int i = 0; i < 3; i++) press(Way.RIGHT);
        session.reset();
        work();
        sent.clear();
        press(Way.RIGHT);
        assertThat(sent().get(0)).isEqualTo("check 6,0 999,0 999,499 0,499");
    }

    @Test
    void soTheyAreWhereTheVendorPutTheCornersElsewhere() {
        readsBack = true;
        ready();
        for (int i = 0; i < 3; i++) press(Way.RIGHT);
        good = c -> {
            deaf = true;
            holds = corners(8, 0, 999, 0, 999, 499, 0, 499);
            return true;
        };
        press(Way.RIGHT);
        assertThat(target(Corners.TL)[0]).isEqualTo(8f);
        assertThat(log.get(log.size() - 1)).isEqualTo("the vendor holds Corners{TL 8,0 TR 999,0 BR 999,499 BL 0,499} instead of Corners{TL 24,0 TR 999,0 BR 999,499 BL 0,499}");
        good = c -> true;
        sent.clear();
        press(Way.RIGHT);
        assertThat(sent().get(0)).isEqualTo("check 14,0 999,0 999,499 0,499");
    }

    // ------------------------------------------------------------------ resets that fail
    @Test
    void aResetThatDoesNotArriveIsSaidAndTheCardStays() {
        ready();
        lost = true;
        session.reset();
        work();
        lost = false;
        noReset = true;
        fullKnown = false;
        session.reset();
        work();
        assertThat(heard).containsExactly("failed NO_ANSWER", "failed NO_ANSWER").inOrder();
        assertThat(session.state()).isEqualTo(State.READY);
        assertThat(log).contains("reset: java.io.IOException: lost");
        assertThat(log.get(log.size() - 1)).isEqualTo("reset: null, the vendor has null");
    }

    /** Nobody knows the whole picture there, and what the vendor reports is none. */
    @Test
    void aResetToNoPictureIsNoReset() {
        fullKnown = false;
        afterReset = corners(500, 0, 400, 0, 999, 499, 0, 499);
        ready();
        session.reset();
        work();
        assertThat(heard).containsExactly("failed NOT_APPLIED");
        assertThat(target(Corners.TL)[0]).isEqualTo(0f);
    }

    @Test
    void aWholePictureThatTheCheckRefusesDoesNotGoOut() {
        ready();
        afterReset = corners(50, 0, 999, 0, 999, 499, 0, 499);
        good = c -> false;
        session.reset();
        work();
        assertThat(heard).containsExactly("failed CHECK_REFUSES");
        assertThat(applied()).isEmpty();
    }

    @Test
    void aVendorThatTakesNoCornersAtAllEndsTheSession() {
        deaf = true;
        afterReset = corners(50, 0, 999, 0, 999, 499, 0, 499);
        ready();
        session.reset();
        work();
        assertThat(heard).containsExactly("refused NOT_APPLIED");
    }

    // ------------------------------------------------------------------ a report of a user is read by these lines
    @Test
    void theLogTellsWhatWentOutAndHowLongItTook() {
        checkTakes = 10;
        applyTakes = 40;
        ready();
        session.move(Way.RIGHT, 0);
        clock += 5;
        work();
        checkTakes = 20;
        applyTakes = 60;
        session.move(Way.DOWN, 0);
        clock += 15;
        session.move(Way.DOWN, 0);                                                // the wait counts from the first of them
        clock += 10;
        work();
        close();
        String first = "Corners{TL 6,0 TR 999,0 BR 999,499 BL 0,499}";
        assertThat(log).containsExactly("open at Corners{TL 0,0 TR 999,0 BR 999,499 BL 0,499} raw -",
                "first corners " + first + " -> 0, read 1: " + first + " raw -",
                "closed at Corners{TL 6,12 TR 999,0 BR 999,499 BL 0,499}; sent 2 (50 ms, at most 60), checks 2 (15 ms, at most 20), behind the key 2 (80 ms, at most 105)").inOrder();
    }

    @Test
    void theLogTellsWhyNothingMoved() {
        holds = corners(980, 0, 990, 0, 999, 499, 0, 499);
        good = c -> c.x(Corners.TL) != 974;
        ready();
        press(Way.LEFT);
        press(Way.RIGHT);
        press(Way.RIGHT);
        lost = true;
        press(Way.LEFT);
        assertThat(log.subList(1, log.size())).containsExactly("the check refuses Corners{TL 974,0 TR 990,0 BR 999,499 BL 0,499}",
                "first corners Corners{TL 986,0 TR 990,0 BR 999,499 BL 0,499} -> 0, read 1: Corners{TL 986,0 TR 990,0 BR 999,499 BL 0,499} raw -",
                "no picture: Corners{TL 992,0 TR 990,0 BR 999,499 BL 0,499}", "move: java.io.IOException: lost").inOrder();
    }

    @Test
    void theLogTellsWhereTheCardOpened() {
        holds = corners(400, 0, 600, 0, 999, 499, 0, 499);
        good = c -> c.x(Corners.TR) - c.x(Corners.TL) >= 500;
        open();
        assertThat(log).containsExactly("open at Corners{TL 400,0 TR 600,0 BR 999,499 BL 0,499} raw -: the check refuses them");
    }

    @Test
    void cornersInNoOrderWaitForTheResetToo() {
        holds = corners(600, 0, 400, 0, 999, 499, 0, 499);
        open();
        assertThat(heard).containsExactly("reset first WRONG_ORDER");
        assertThat(log).containsExactly("open at Corners{TL 600,0 TR 400,0 BR 999,499 BL 0,499} raw -: not in the order of a picture");
    }

    @Test
    void aRuleOfTheStockIsInTheLog() {
        rule = 77;
        open();
        assertThat(log).containsExactly("refused by a rule of the stock");
    }

    /** The first corners are not read back, and the old ones do not go out either. */
    @Test
    void theLogTellsOfAVendorThatGoesAwayInTheMiddle() {
        ready();
        log.clear();
        good = c -> {
            badCorners = "gone";
            return true;
        };
        press(Way.RIGHT);
        assertThat(log).containsExactly("read: gone", "first corners Corners{TL 6,0 TR 999,0 BR 999,499 BL 0,499} -> 0, read 1: -",
                "read: gone", "first corners Corners{TL 6,0 TR 999,0 BR 999,499 BL 0,499} -> 0, read 2: -",
                "read: gone", "first corners Corners{TL 6,0 TR 999,0 BR 999,499 BL 0,499} -> 0, read 3: -",
                "the old corners again -> 0", "refused: the vendor does not have the new corners").inOrder();
    }

    @Test
    void oldCornersThatDoNotGoOutEitherAreInTheLog() {
        deaf = true;
        ready();
        log.clear();
        int[] asked = {0};
        good = c -> {
            if (asked[0]++ > 0) throw new IllegalStateException("gone");
            return true;
        };
        for (int i = 0; i < 3; i++) session.move(Way.RIGHT, 0);
        work();
        assertThat(log).contains("the old corners again: java.lang.IllegalStateException: gone");
        assertThat(heard).containsExactly("refused NOT_APPLIED");
    }

    @Test
    void theLogTellsWhatIsOwedAtTheEnd() {
        ready();
        press(Way.RIGHT);
        holds = corners(100, 0, 999, 0, 999, 499, 0, 499);
        closes = false;
        log.clear();
        close();
        assertThat(log.get(0)).isEqualTo("a closing call is still owed");
        assertThat(log.get(1)).startsWith("closed at Corners{TL 6,0 TR 999,0 BR 999,499 BL 0,499}, the vendor has Corners{TL 100,0 TR 999,0 BR 999,499 BL 0,499}; sent 1");
        assertThat(heard).containsExactly("left");                                // saved is what the vendor has
    }

    @Test
    void aCardThatClosesNormallyOwesNothing() {
        ready();
        log.clear();
        close();
        assertThat(log).containsExactly("closed at Corners{TL 0,0 TR 999,0 BR 999,499 BL 0,499}; sent 0, checks 0, behind the key 0");
    }

    @Test
    void theLastMoveStaysOutUnderAnAutoKeystoneAndIsLostWithTheVendor() {
        ready();
        up = false;
        session.move(Way.RIGHT, 0);
        up = true;
        GeometryOwner.keystone(() -> true);
        close();
        assertThat(applied()).isEmpty();
        assertThat(log).contains("the last move stays out: an auto keystone runs");
    }

    @Test
    void aLastMoveThatGetsLostIsInTheLog() {
        ready();
        up = false;
        session.move(Way.RIGHT, 0);
        up = true;
        lost = true;
        close();
        assertThat(log).contains("the last move: java.io.IOException: lost");
        assertThat(heard).containsExactly("left");
    }

    @Test
    void withoutAVendorTheClosingCallsWait() {
        ready();
        up = false;
        close();
        assertThat(log.get(log.size() - 1)).isEqualTo("the closing calls wait for the next connection");
    }
}
