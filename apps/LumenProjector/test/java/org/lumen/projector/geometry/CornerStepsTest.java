// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Predicate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.lumen.control.Projector;
import org.lumen.menu.ProjectorFeatures.CornerMoves;
import org.lumen.menu.ProjectorFeatures.LensPositions;
import org.lumen.menu.ProjectorFeatures.LensSteps;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;

/** A corner that the network API moves: what is sent, what is answered, and that nothing moves which may not. */
public final class CornerStepsTest {
    private static final int W = 1000, H = 500, RULE = 7;
    private static final String WHOLE = "0,0 999,0 999,499 0,499";

    private final List<String> sent = new ArrayList<>(), log = new ArrayList<>();
    private final List<Long> waited = new ArrayList<>();
    private Corners holds = corners(0, 0, W - 1, 0, W - 1, H - 1, 0, H - 1);
    private Predicate<Corners> good = c -> true;
    private boolean up = true, opens = true, deaf, anywhere = true, keystone, covered, coversAfter;
    private int rule;
    /** The calls that begin so get lost. */
    private String lost = "-";
    /** So many reads still say what was there before a move. */
    private int late;
    private Corners before;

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
        private void call(String what) throws IOException {
            sent.add(what);
            if (what.startsWith(lost)) throw new IOException("lost");
        }

        @Override public int refusal() { return rule; }

        @Override public boolean open(String who) throws Exception {
            call("open");
            return opens;
        }

        @Override public Corners read() throws Exception {
            call("read");
            if (holds == null) return null;
            return before != null && late-- > 0 ? before.copy() : holds.copy();
        }

        @Override public boolean check(Corners c) throws Exception {
            call("check " + text(c));
            return good.test(c);
        }

        @Override public int apply(Corners c) throws Exception {
            call("apply " + text(c));
            before = holds;
            if (!deaf) holds = c.copy();
            covered |= coversAfter;
            return 5;
        }

        @Override public String reset() { throw new AssertionError("nobody asked for a reset"); }

        @Override public boolean startsAnywhere() { return anywhere; }

        @Override public void firstKey() throws Exception { call("first key"); }

        @Override public void finish(boolean saved) { sent.add("finish " + saved); }

        @Override public boolean close(String who, boolean moved) {
            sent.add("close");
            return true;
        }

        @Override public boolean badReply(Throwable t) { return false; }
    };

    /** The vendor's thread: one job after the other, also those that a job asks for. */
    private final CardVendor<CornersIo> vendor = new CardVendor<CornersIo>() {
        private final Deque<Job<CornersIo>> queue = new ArrayDeque<>();
        private boolean works;

        @Override public boolean ready() { return up; }

        @Override public boolean run(Job<CornersIo> job) {
            if (!up) return false;
            queue.add(job);
            if (works) return true;
            works = true;
            try {
                for (Job<CornersIo> j; (j = queue.poll()) != null; ) j.run(io);
            } catch (Exception e) {
                log.add("job: " + e);
            } finally {
                works = false;
            }
            return true;
        }
    };

    private final CornerSteps steps = new CornerSteps(() -> vendor, id -> "rule_" + id, () -> covered, () -> 0, waited::add, log::add);

    private Result step(String corner, String dir, int n) {
        Result r = steps.cornerStep(corner, dir, n);
        assertWithMessage("somebody still has the picture").that(GeometryOwner.busy()).isFalse();
        return r;
    }

    private void refused(Result r, String why) {
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo(why);
        assertThat(sent.stream().filter(s -> s.startsWith("apply"))).isEmpty();
    }

    @AfterEach
    void nothingRuns() {
        GeometryOwner.keystone(null);
        GeometryOwner.closed(this);
    }

    @Test
    void theStepsAreOneMoveOfTheCard() {
        assertThat(step("top_left", "right", 3).kind).isEqualTo(ResultKind.DONE);
        assertThat(sent).containsExactly("open", "read", "first key", "check 3,0 999,0 999,499 0,499", "apply 3,0 999,0 999,499 0,499", "read", "read",
                "finish true", "read", "close").inOrder();
        assertThat(waited).isEmpty();
        assertWithMessage("what the vendor answered").that(log.stream().filter(l -> l.contains("-> 5, read 1"))).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"top_left, down, '0,2 999,0 999,499 0,499'", "top_right, left, '0,0 997,0 999,499 0,499'", "bottom_right, up, '0,0 999,0 999,497 0,499'",
        "bottom_left, right, '0,0 999,0 999,499 2,499'"})
    void eachCornerHasItsName(String corner, String dir, String there) {
        assertThat(step(corner, dir, 2).kind).isEqualTo(ResultKind.DONE);
        assertThat(text(holds)).isEqualTo(there);
    }

    /** The edge of the panel is the end, and there nothing is sent at all. */
    @ParameterizedTest
    @CsvSource({"top_left, left", "top_left, up", "top_right, right", "top_right, up", "bottom_right, right", "bottom_right, down", "bottom_left, left", "bottom_left, down"})
    void atTheEdgeOfThePanelNothingMoves(String corner, String dir) {
        refused(step(corner, dir, 1), LensSteps.AT_END);
        assertThat(sent).containsExactly("open", "read", "finish false", "close").inOrder();
    }

    @Test
    void theEdgeCutsTheStepsShort() {
        holds = corners(2, 0, W - 1, 0, W - 1, H - 1, 0, H - 1);
        assertThat(step("top_left", "left", 100).kind).isEqualTo(ResultKind.DONE);
        assertThat(text(holds)).isEqualTo(WHOLE);
    }

    /** All or nothing: the vendor is asked for the last place alone. */
    @Test
    void aPlaceThatTheVendorRefusesLeavesTheCornerWhereItIs() {
        good = c -> c.x(Corners.TL) <= 5;
        refused(step("top_left", "right", 6), LensSteps.AT_END);
        assertThat(sent).contains("check 6,0 999,0 999,499 0,499");
        assertThat(text(holds)).isEqualTo(WHOLE);
        assertThat(step("top_left", "right", 5).kind).isEqualTo(ResultKind.DONE);
    }

    /** The card takes some pixels more or less for the same place, and a step is one. */
    @Test
    void aVendorThatKeepsTheOldCornersDidNotTakeAPixel() {
        deaf = true;
        assertThat(step("top_left", "right", 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(log).contains("the vendor still has Corners{TL 0,0 TR 999,0 BR 999,499 BL 0,499}");
        assertThat(waited).containsExactly(80L, 80L);
        assertThat(sent.get(sent.size() - 1)).isEqualTo("close");
    }

    @Test
    void aVendorThatNeedsAMomentHasItsTime() {
        late = 3;                                                                  // one for the session, two here
        assertThat(step("top_left", "right", 1).kind).isEqualTo(ResultKind.DONE);
        assertThat(waited).containsExactly(80L, 80L);
    }

    @Test
    void aVendorThatPutsNothingThereGetsTheOldCornersBack() {
        deaf = true;
        assertThat(step("top_left", "right", 50).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).contains("apply " + WHOLE);
    }

    @Test
    void cornersThatOnlyTheResetHelpsStay() {
        anywhere = false;
        good = c -> false;
        refused(step("top_left", "right", 1), CornerMoves.RESET_FIRST);
        assertThat(sent.get(sent.size() - 1)).isEqualTo("close");
    }

    @Test
    void aRuleOfTheStockIsNamed() {
        rule = RULE;
        refused(step("top_left", "right", 1), "rule_" + RULE);
        assertThat(sent).isEmpty();
    }

    @Test
    void whileSomebodyElseHasThePictureNothingIsSent() {
        for (GeometryOwner.Tool t : new GeometryOwner.Tool[] {GeometryOwner.Tool.CORNERS, GeometryOwner.Tool.ZOOM, GeometryOwner.Tool.MEMORY, GeometryOwner.Tool.STEPS}) {
            GeometryOwner.opened(t, this);
            Result r = steps.cornerStep("top_left", "right", 1);
            assertThat(GeometryOwner.holds(this)).isTrue();
            refused(r, LensPositions.SCREEN_OPEN);
        }
        GeometryOwner.closed(this);
        GeometryOwner.keystone(() -> true);
        refused(step("top_left", "right", 1), LensPositions.SCREEN_OPEN);
        assertThat(sent).isEmpty();
    }

    /** It measures the picture. What was opened is closed. */
    @Test
    void anAutoKeystoneThatStartsMeanwhileKeepsTheCorner() {
        GeometryOwner.keystone(() -> keystone);
        anywhere = false;                                                          // so that the check is asked at the opening
        good = c -> keystone = true;
        refused(step("top_left", "right", 1), LensPositions.SCREEN_OPEN);
        assertThat(sent.get(sent.size() - 1)).isEqualTo("close");
    }

    /** Somebody comes near the lens while the session opens: asked right before the corner goes out, and said in the answer. */
    @Test
    void theEyeProtectionKeepsACornerThatWasOnItsWay() {
        good = c -> covered = true;
        refused(step("top_left", "right", 1), LensPositions.EYE_PROTECTION);
        assertThat(sent).containsExactly("open", "read", "first key", "check 1,0 999,0 999,499 0,499", "finish false", "close").inOrder();
        assertThat(text(holds)).isEqualTo(WHOLE);
        sent.clear();
        refused(step("top_left", "right", 1), LensPositions.EYE_PROTECTION);
        assertWithMessage("it is there from the start").that(sent).isEmpty();
    }

    /** The way back moves the picture too. */
    @Test
    void underTheEyeProtectionTheOldCornersDoNotGoOutEither() {
        deaf = coversAfter = true;
        Result r = step("top_left", "right", 50);
        assertThat(r.reason).isEqualTo(LensPositions.EYE_PROTECTION);
        assertThat(sent.stream().filter(s -> s.startsWith("apply"))).containsExactly("apply 50,0 999,0 999,499 0,499");
        assertThat(sent.get(sent.size() - 1)).isEqualTo("close");
    }

    @Test
    void whatNobodyKnowsMovesNothing() {
        assertThat(step("middle", "up", 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(step("top_left", "in", 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(step("top_left", null, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(step(null, "up", 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(step("top_left", "right", 0).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).isEmpty();
    }

    @Test
    void withoutAVendorNothingIsReady() {
        up = false;
        assertThat(step("top_left", "right", 1).kind).isEqualTo(ResultKind.NOT_READY);
        assertThat(steps.corners()).isNull();
    }

    @ParameterizedTest
    @CsvSource({"open", "read", "check", "apply"})
    void aLostCallFailsAndTheRestIsClosed(String call) {
        lost = call;
        assertThat(step("top_left", "right", 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent.contains("close")).isEqualTo(!call.equals("open"));
    }

    @Test
    void anOpeningThatIsNotTakenSendsNothingMore() {
        opens = false;
        assertThat(step("top_left", "right", 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open");
    }

    @Test
    void theCornersAreReadWithoutASession() {
        holds = corners(1, 2, 990, 4, 995, 496, 7, 498);
        Projector.Corners is = steps.corners();
        assertThat(is.width).isEqualTo(W);
        assertThat(is.height).isEqualTo(H);
        assertThat(is.x).isEqualTo(new int[] {1, 990, 995, 7});
        assertThat(is.y).isEqualTo(new int[] {2, 4, 496, 498});
        assertThat(sent).containsExactly("read");
        holds = null;
        assertThat(steps.corners()).isNull();
        lost = "read";
        assertThat(steps.corners()).isNull();
        assertThat(log).contains("read: java.io.IOException: lost");
    }

    /** While it waits for the vendor's thread: it stays stopped, and nothing stays open. */
    @Test
    void aCallerThatIsStoppedStaysStopped() {
        Thread.currentThread().interrupt();
        Result r = step("top_left", "right", 1);
        assertThat(Thread.interrupted()).isTrue();
        assertThat(r.kind).isAnyOf(ResultKind.DONE, ResultKind.FAILED);
        assertThat(sent.get(sent.size() - 1)).isEqualTo("close");
    }
}
