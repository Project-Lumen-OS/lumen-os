// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.menu.PictureSpot;
import org.lumen.projector.geometry.ShiftIo.Kind;
import org.lumen.projector.geometry.ShiftIo.Says;
import org.lumen.projector.geometry.ZoomIo.Answer;
import org.lumen.projector.geometry.ZoomSession.Due;
import org.lumen.projector.geometry.ZoomSession.State;
import org.lumen.projector.geometry.ZoomSession.Why;

/** The zoom screen against a projector that moves its lens, stands at an end, loses calls or loses count. */
public final class ZoomSessionTest {
    /** One limit position, the steps 0..3 of the lens, two digital ones: 0 is the biggest picture and 6 the smallest. */
    private static final ZoomScale DIAL = new ZoomScale(new ZoomScale.Bounds(10, 4, 10), 3, 1, 0, 2);
    private static final PictureSpot WHOLE = PictureSpot.of(new int[] {0, 0, 100, 0, 100, 50, 0, 50}, 100, 50, 0);

    private final List<String> sent = new ArrayList<>(), heard = new ArrayList<>();
    private final Deque<CardVendor.Job<ZoomIo>> queue = new ArrayDeque<>();
    private boolean up = true, opens = true, closes = true, sizes = true, lostSizes, lost;
    private int drawn;
    private final List<String> log = new ArrayList<>();
    private int at = 2, rule;
    private Answer answer = Answer.MOVED;
    private long time = 1_000, resetWaits = -1;
    private ShiftIo.Place place = ShiftIo.Place.of(WHOLE), pressed = ShiftIo.Place.SAME, released = ShiftIo.Place.SAME;
    private Runnable whilePressed = () -> { };

    private ZoomIo.Size size() { return new ZoomIo.Size(DIAL, at, Math.max(0, Math.min(3, at - 1)), 130, 132); }

    private final ShiftIo shift = new ShiftIo() {
        @Override public Place press(Way way, boolean repeat) throws Exception {
            call((repeat ? "held " : "press ") + way);
            return pressed;
        }

        @Override public Place fine(Way way) throws Exception {
            call("fine " + way);
            return pressed;
        }

        @Override public Place release(Way way) throws Exception {
            call("release " + way);
            return released;
        }

        @Override public Place look() throws Exception {
            call("look");
            return place;
        }
    };

    private void call(String what) throws IOException {
        sent.add(what);
        if (lost) throw new IOException("lost");
    }

    private final ZoomIo io = new ZoomIo() {
        @Override public int refusal() { return rule; }

        @Override public boolean open(String who) throws Exception {
            call("open");
            return opens;
        }

        @Override public Size size(Size last) throws Exception {
            call(last == null ? "sizes" : "size");
            return sizes ? ZoomSessionTest.this.size() : null;
        }

        @Override public Press press(Size last, int dir) throws Exception {
            call(dir > 0 ? "smaller" : "bigger");
            whilePressed.run();
            if (answer == Answer.MOVED) at += dir;
            return new Press(answer, ZoomSessionTest.this.size());
        }

        @Override public int lens() { return ZoomSessionTest.this.size().lens; }

        @Override public long reset() throws Exception {
            call("reset");
            at = 0;
            return resetWaits;
        }

        @Override public long home() throws Exception {
            call("home");
            return -1;
        }

        @Override public ShiftIo shift() { return shift; }

        @Override public Size page(boolean position, Size last) throws Exception {
            call(position ? "to the place" : "to the size");
            return lostSizes ? null : last;
        }

        @Override public void key(boolean position) throws Exception { call("key " + (position ? "place" : "size")); }

        @Override public Size rested(Size last) throws Exception {
            call("rested");
            return last;
        }

        @Override public boolean close(String who, boolean moved) {
            sent.add(moved ? "close, the lens moved" : "close");
            return closes;
        }

        @Override public boolean badReply(Throwable t) { return false; }
    };

    private final CardVendor<ZoomIo> vendor = new CardVendor<ZoomIo>() {
        @Override public boolean ready() { return up; }

        @Override public boolean run(Job<ZoomIo> job) { return up && queue.add(job); }
    };

    private final ZoomSession.Card card = new ZoomSession.Card() {
        @Override public void changed() { drawn++; }

        @Override public void refused(Why why, int text) { heard.add(text != 0 ? "rule " + text : "" + why); }

        @Override public void later(Due due, long ms) { heard.add(due + " " + ms); }
    };

    private ZoomSession session;

    @AfterEach public void free() {
        GeometryOwner.keystone(() -> false);
        GeometryOwner.closed(this);
    }

    private void work() {
        for (CardVendor.Job<ZoomIo> j; (j = queue.poll()) != null; ) {
            try {
                j.run(io);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }
    }

    private List<String> sent() {
        work();
        List<String> out = new ArrayList<>(sent);
        sent.clear();
        return out;
    }

    private void open(boolean size, Kind kind) {
        session = new ZoomSession(vendor, size, kind, card, () -> time, ms -> sent.add("pause " + ms), log::add);
        assertThat(session.start()).isTrue();
        work();
    }

    private void opened(boolean size, Kind kind) {
        open(size, kind);
        assertThat(session.state()).isEqualTo(State.READY);
        sent.clear();
        heard.clear();
        log.clear();
        drawn = 0;
    }

    /** A key every 220 ms, as slow as the stock takes them. */
    private void size(int dir) {
        time += ZoomSession.GAP_MS;
        session.size(dir);
    }

    // ------------------------------------------------------------------ the session

    @Test public void whatIsOpenedIsClosed() {
        open(true, Kind.DIGITAL);
        assertThat(sent()).containsExactly("open", "sizes", "look").inOrder();
        assertThat(session.says()).isEqualTo(Says.NOTHING);
        assertThat(session.picture()).isSameInstanceAs(WHOLE);
        boolean[] left = {false};
        session.close(() -> left[0] = true);
        assertThat(left[0]).isFalse();
        assertThat(sent()).containsExactly("close");
        assertThat(left[0]).isTrue();
    }

    @Test public void aRuleOfTheStockOpensNothing() {
        rule = 7;
        open(true, Kind.NONE);
        session.close(() -> heard.add("left"));
        assertThat(sent()).isEmpty();
        assertThat(heard).containsExactly("rule 7", "left").inOrder();
    }

    @Test public void aKeystoneThatRunsKeepsItShut() {
        GeometryOwner.keystone(() -> true);
        open(true, Kind.NONE);
        assertThat(sent()).isEmpty();
        assertThat(heard).containsExactly("KEYSTONE_RUNS");
    }

    /** The bracket went out in part, so it is closed. */
    @Test public void anOpeningThatFailsHalfWayIsClosed() {
        lost = true;
        open(true, Kind.NONE);
        lost = false;
        assertThat(heard).containsExactly("NO_ANSWER");
        session.close(() -> { });
        assertThat(sent()).containsExactly("open", "close").inOrder();
    }

    @Test public void anOpeningThatDidNotArriveOwesNothing() {
        opens = false;
        open(true, Kind.NONE);
        session.close(() -> { });
        assertThat(sent()).containsExactly("open");
        assertThat(heard).containsExactly("NO_ANSWER");
    }

    @Test public void aScreenThatIsGoneBeforeTheVendorAnswersOpensNothing() {
        session = new ZoomSession(vendor, true, Kind.NONE, card, () -> time, ms -> { }, line -> { });
        session.start();
        session.close(() -> { });
        assertThat(sent()).isEmpty();
    }

    @Test public void withoutAVendorTheMotorsAreFreeAtOnce() {
        opened(true, Kind.NONE);
        up = false;
        session.close(() -> heard.add("left"));
        assertThat(heard).containsExactly("left");
    }

    // ------------------------------------------------------------------ the size

    @Test public void aPressIsOnePlace() {
        opened(true, Kind.NONE);
        size(1);
        assertThat(sent()).containsExactly("smaller");
        assertThat(session.size().at).isEqualTo(3);
        size(-1);
        size(-1);
        assertThat(sent()).containsExactly("bigger", "bigger");
        assertThat(session.size().at).isEqualTo(1);
    }

    @Test public void fastKeysAreDropped() {
        opened(true, Kind.NONE);
        size(1);
        time += ZoomSession.GAP_MS - 1;
        session.size(1);
        assertThat(sent()).containsExactly("smaller");
    }

    @Test public void noMoreThanTwoPressesWaitAndTheKeyUpDropsThem() {
        opened(true, Kind.NONE);
        whilePressed = () -> {
            whilePressed = () -> { };
            for (int i = 0; i < 5; i++) size(1);
        };
        at = 0;
        size(1);
        assertThat(sent()).containsExactly("smaller", "smaller", "smaller");
        whilePressed = () -> {
            size(1);
            session.sizeUp();
        };
        size(1);
        assertThat(sent()).containsExactly("smaller");
    }

    @Test public void theOtherWayTakesTheWaitingPressesBack() {
        opened(true, Kind.NONE);
        whilePressed = () -> {
            whilePressed = () -> { };
            size(1);
            size(1);
            size(-1);
        };
        size(1);
        assertThat(sent()).containsExactly("smaller", "bigger").inOrder();
    }

    @Test public void theEndsAndARefusalAreSaidAndDropWhatWaits() {
        opened(true, Kind.NONE);
        Object[][] all = {{Answer.END, 1, Says.SMALLEST}, {Answer.END, -1, Says.BIGGEST}, {Answer.REFUSED, 1, Says.REFUSED}};
        for (Object[] a : all) {
            answer = (Answer) a[0];
            int dir = (int) a[1];
            whilePressed = () -> size(dir);
            size(dir);
            assertThat(sent()).hasSize(1);
            assertThat(session.says()).isEqualTo(a[2]);
        }
        whilePressed = () -> { };
        answer = Answer.MOVED;
        size(-1);
        work();
        assertThat(session.says()).isEqualTo(Says.NOTHING);
    }

    /** Its count is not ours: nothing more goes out, and no autofocus either. */
    @Test public void aLensThatIsElsewhereEndsTheSession() {
        opened(true, Kind.DIGITAL);
        answer = Answer.LOST;
        at = 4;
        whilePressed = () -> size(1);
        size(1);
        assertThat(sent()).containsExactly("smaller");
        session.close(() -> { });
        assertThat(sent()).containsExactly("close");
        assertThat(heard).containsExactly("LENS_LOST");
    }

    @Test public void aLostCallIsSaidAndTheNextKeyGoesOut() {
        opened(true, Kind.NONE);
        lost = true;
        size(1);
        work();
        assertThat(session.says()).isEqualTo(Says.REFUSED);
        lost = false;
        size(1);
        assertThat(sent()).containsExactly("smaller", "smaller");
        assertThat(session.says()).isEqualTo(Says.NOTHING);
    }

    /** The picture gets smaller inside the panel only there. */
    @Test public void afterADigitalStepThePictureIsLookedFor() {
        opened(true, Kind.DIGITAL);
        at = 3;
        size(1);
        assertThat(sent()).containsExactly("smaller");
        size(1);
        assertThat(sent()).containsExactly("smaller", "look").inOrder();
        size(-1);
        assertThat(sent()).containsExactly("bigger", "look").inOrder();
    }

    @Test public void theStockFocusesOnlyAfterAnotherStepOfTheLens() {
        opened(true, Kind.NONE);
        for (int dir : new int[] {1, 1, -1, -1}) {
            size(dir);
            work();
        }
        sent();
        session.close(() -> { });
        assertThat(sent()).containsExactly("close");
        opened(true, Kind.NONE);
        size(1);
        sent();
        session.close(() -> { });
        assertThat(sent()).containsExactly("close, the lens moved");
    }

    @Test public void aKeystoneThatStartsEndsTheSession() {
        opened(true, Kind.LENS);
        GeometryOwner.keystone(() -> true);
        size(1);
        assertThat(sent()).isEmpty();
        assertThat(heard).containsExactly("KEYSTONE_RUNS");
        size(1);
        session.reset();
        assertThat(sent()).containsExactly("release null");               // a motor stops all the same
    }

    // ------------------------------------------------------------------ the reset

    @Test public void theZoomAloneGoesOnAsItWas() {
        opened(true, Kind.DIGITAL);
        session.turn();
        sent();
        session.reset();
        assertThat(session.says()).isEqualTo(Says.WAIT);
        assertThat(sent()).containsExactly("reset", "size", "look").inOrder();
        assertThat(session.says()).isEqualTo(Says.RESET);
        assertThat(session.position()).isFalse();                         // a whole picture has no room to move
        assertThat(session.size().at).isEqualTo(0);
    }

    @Test public void theWholeResetBeginsTheDialAnew() {
        resetWaits = 500;
        opened(true, Kind.LENS);
        session.reset();
        assertThat(sent()).containsExactly("release null", "reset", "pause 500", "sizes", "look").inOrder();
    }

    /** A vendor without a call for the place alone: its screen gets the reset that there is, and waits as long for it. */
    @Test public void withoutACallOfItsOwnThePlaceIsResetWithTheRest() throws Exception {
        ZoomIo plain = (ZoomIo) Proxy.newProxyInstance(ZoomIo.class.getClassLoader(), new Class<?>[] {ZoomIo.class},
                (p, m, args) -> m.getName().equals("reset") ? (Object) 700L : InvocationHandler.invokeDefault(p, m, args));
        assertThat(plain.home()).isEqualTo(700L);
    }

    @Test public void keysDuringTheResetAreDropped() {
        opened(true, Kind.LENS);
        session.reset();
        size(1);
        session.shift(Way.UP, false);
        session.turn();
        session.reset();
        assertThat(sent()).containsExactly("release null", "reset", "size", "look").inOrder();
        size(1);
        assertThat(sent()).containsExactly("smaller");
    }

    @Test public void aScreenThatGoesDuringTheResetOnlyCloses() {
        resetWaits = 500;
        opened(true, Kind.LENS);
        session.reset();
        session.close(() -> { });
        assertThat(sent()).containsExactly("release null", "close").inOrder();
    }

    // ------------------------------------------------------------------ the place

    @Test public void theFirstKeyOfEachPageIsTold() {
        opened(true, Kind.LENS);
        session.key();
        session.key();
        session.turn();
        session.key();
        session.key();
        session.turn();
        session.key();
        assertThat(sent()).containsExactly("key size", "to the place", "look", "key place", "to the size", "key size").inOrder();
    }

    @Test public void stepsInThePanelGoOutOneAtATime() {
        opened(true, Kind.DIGITAL);
        session.turn();
        sent();
        session.shift(Way.LEFT, false);
        time += 1_000;
        session.shift(Way.LEFT, true);                                    // the first one is not done
        assertThat(sent()).containsExactly("press LEFT");
        time += ZoomSession.GAP_MS - 1;
        session.shift(Way.LEFT, true);
        session.release(Way.LEFT);
        assertThat(sent()).containsExactly("held LEFT");
        session.shift(Way.LEFT, true);
        assertThat(sent()).isEmpty();
    }

    /** A slow vendor must not get a queue of repeats: the stop runs right behind the one call in front of it. */
    @Test public void whileAMotorRunsEveryPressAndStopGoesOutButOneRepeat() {
        for (Kind k : new Kind[] {Kind.LENS, Kind.HEAD}) {
            opened(k == Kind.LENS, k);
            if (k == Kind.LENS) session.turn();
            sent();
            session.shift(Way.UP, false);
            for (int i = 0; i < 5; i++) session.shift(Way.UP, true);
            session.release(Way.UP);
            session.shift(Way.LEFT, false);
            session.release(Way.LEFT);
            assertThat(sent()).containsExactly("press UP", "release UP", "press LEFT", "release LEFT").inOrder();
            for (int i = 0; i < 5; i++) session.shift(Way.UP, true);
            assertThat(sent()).containsExactly("held UP");
        }
    }

    @Test public void aStopGoesOutThoughTheSessionIsOver() {
        opened(false, Kind.HEAD);
        session.shift(Way.UP, false);
        sent();
        GeometryOwner.keystone(() -> true);
        session.shift(Way.UP, true);
        session.release(Way.UP);
        assertThat(sent()).containsExactly("release UP");
    }

    @Test public void smallStepsComeAtMostEvery150Ms() {
        opened(true, Kind.LENS);
        session.turn();
        session.toggleFine();
        assertThat(session.fine()).isTrue();
        sent();
        pressed = ShiftIo.Place.SAME.rests(300);
        for (int i = 0; i < 4; i++) {
            time += 50;
            session.shift(Way.RIGHT, i > 0);
            work();
        }
        assertThat(sent()).containsExactly("fine RIGHT", "fine RIGHT");
        assertThat(heard).containsExactly("REST 300", "REST 300");
        session.due(Due.REST);
        assertThat(sent()).containsExactly("rested", "look").inOrder();
    }

    @Test public void whoMovesIsLookedForUntilItRests() {
        opened(true, Kind.LENS);
        session.turn();
        sent();
        heard.clear();
        LensSpot there = LensSpot.of("0,0.5", "0,0", 0, LensSpot.Motion.MOVES);
        place = ShiftIo.Place.of(there).says(Says.MOVES).again(300);
        released = ShiftIo.Place.SAME.again(0);
        session.release(Way.RIGHT);
        assertThat(sent()).containsExactly("release RIGHT", "look").inOrder();
        assertThat(session.lens()).isSameInstanceAs(there);
        assertThat(session.says()).isEqualTo(Says.MOVES);
        assertThat(heard).containsExactly("LOOK 300");
        time += 300;
        place = ShiftIo.Place.of(there);
        session.due(Due.LOOK);
        assertThat(sent()).containsExactly("look");
        assertThat(session.says()).isEqualTo(Says.NOTHING);
        assertThat(heard).hasSize(1);
    }

    @Test public void anArrowThatStepsAsksForOneLookInAWhile() {
        opened(false, Kind.HEAD);
        pressed = ShiftIo.Place.SAME.again(300);
        for (int i = 0; i < 5; i++) {
            session.shift(Way.UP, i > 0);
            work();
            time += 50;
        }
        assertThat(heard).containsExactly("LOOK 300");
    }

    /** The lens may still travel home while the page of the size is up: the frame follows it, and the line stays with the size. */
    @Test public void onThePageOfTheSizeALookSaysNothing() {
        opened(true, Kind.LENS);
        answer = Answer.END;
        size(1);
        work();
        place = ShiftIo.Place.of(LensSpot.UNKNOWN).says(Says.UNKNOWN);
        session.due(Due.LOOK);
        work();
        assertThat(session.says()).isEqualTo(Says.SMALLEST);
        assertThat(session.lens()).isSameInstanceAs(LensSpot.UNKNOWN);
    }

    // ------------------------------------------------------------------ no sizes

    @Test public void withoutSizesThePictureCanStillBeMoved() {
        sizes = false;
        opened(true, Kind.DIGITAL);
        assertThat(session.position()).isTrue();
        assertThat(session.size()).isNull();
        size(1);
        session.turn();
        assertThat(session.position()).isTrue();
        assertThat(session.says()).isEqualTo(Says.NO_SIZES);
        session.shift(Way.UP, false);
        assertThat(sent()).containsExactly("press UP");
    }

    @Test public void sizesThatGetLostLeaveThePlaceAndAResetMayBringThemBack() {
        resetWaits = 500;
        opened(true, Kind.LENS);
        session.turn();
        sent();
        lostSizes = true;
        session.turn();
        assertThat(sent()).containsExactly("to the size", "to the place").inOrder();
        assertThat(session.position()).isTrue();
        assertThat(session.says()).isEqualTo(Says.NO_SIZES);
        lostSizes = false;
        session.reset();
        work();
        assertThat(session.size()).isNotNull();
        assertThat(session.position()).isTrue();
        session.turn();
        assertThat(session.position()).isFalse();
    }

    @Test public void withoutSizesAndWithoutAPlaceThereIsNothingToDo() {
        sizes = false;
        open(true, Kind.NONE);
        assertThat(heard).containsExactly("NO_ANSWER");
    }

    @Test public void aScreenThatOnlyMovesThePictureAsksForNoSize() {
        open(false, Kind.HEAD);
        assertThat(session.position()).isTrue();
        session.turn();
        session.close(() -> { });
        assertThat(sent()).containsExactlyElementsIn(List.of("open", "to the place", "look", "close")).inOrder();
        assertThat(heard).isEqualTo(Collections.emptyList());
    }

    /** The lens shift with a row of its own: the arrows move the lens at once, small steps too, and the reset is that of this page. */
    @Test public void aLensShiftOnAPageOfItsOwn() {
        open(false, Kind.LENS);
        assertThat(sent()).containsExactly("open", "to the place", "look").inOrder();
        session.shift(Way.LEFT, false);
        session.release(Way.LEFT);
        assertThat(sent()).containsExactly("press LEFT", "release LEFT").inOrder();
        session.toggleFine();
        time += 1_000;
        session.shift(Way.UP, false);
        assertThat(sent()).containsExactly("fine UP");
        session.reset();
        assertThat(sent()).containsExactly("release null", "home", "look").inOrder();
        assertThat(session.says()).isEqualTo(Says.RESET);
        assertThat(session.position()).isTrue();
    }

    // ------------------------------------------------------------------ a vendor that goes and comes

    @Test public void withoutAVendorTheScreenDoesNotStart() {
        up = false;
        session = new ZoomSession(vendor, true, Kind.NONE, card, () -> time, ms -> { }, log::add);
        assertThat(session.start()).isFalse();
    }

    @Test public void aPressWhileTheVendorWasAwayGoesOutWithTheNextOne() {
        opened(true, Kind.NONE);
        up = false;
        size(1);
        up = true;
        size(1);
        assertThat(sent()).containsExactly("smaller", "smaller");
    }

    /** A slow vendor must not get a queue of presses: the ones that wait go out in the job of the first. */
    @Test public void pressesThatWaitAreOneJob() {
        opened(true, Kind.NONE);
        size(1);
        size(1);
        assertThat(queue).hasSize(1);
        assertThat(sent()).containsExactly("smaller", "smaller");
        size(1);
        assertThat(queue).hasSize(1);
    }

    @Test public void pressesThatWaitBehindALostCallAreDropped() {
        opened(true, Kind.NONE);
        lost = true;
        size(1);
        size(1);
        assertThat(sent()).containsExactly("smaller");
        assertThat(log).containsExactly("press: java.io.IOException: lost");
        lost = false;
        size(1);
        assertThat(sent()).containsExactly("smaller");
    }

    @Test public void theStopAndTheOtherPageDropWhatWaits() {
        opened(true, Kind.LENS);
        size(1);
        size(1);
        session.stop();
        assertThat(sent()).containsExactly("release null");
        size(1);
        session.turn();
        assertThat(sent()).containsExactly("to the place", "look").inOrder();
    }

    // ------------------------------------------------------------------ what the lens did

    /** The first step of the lens is a step like the others. */
    @Test public void theFirstStepOfTheLensCountsForTheAutofocus() {
        at = 1;
        opened(true, Kind.NONE);
        size(1);
        sent();
        session.close(() -> { });
        assertThat(sent()).containsExactly("close, the lens moved");
        at = 2;
        opened(true, Kind.NONE);
        size(-1);
        sent();
        session.close(() -> { });
        assertThat(sent()).containsExactly("close, the lens moved");
        assertThat(log).containsExactly("bigger: MOVED, size 6 of 7, lens 0", "closed: lens 1 -> 0").inOrder();
    }

    @Test public void aClosingCallThatDidNotGoOutIsInTheLog() {
        opened(true, Kind.NONE);
        closes = false;
        session.close(() -> { });
        work();
        assertThat(log).containsExactly("a closing call is still owed", "closed: lens 1 -> 1").inOrder();
    }

    // ------------------------------------------------------------------ the reset

    @Test public void aResetThatGetsLostIsSaid() {
        opened(true, Kind.NONE);
        lost = true;
        session.reset();
        work();
        assertThat(session.says()).isEqualTo(Says.REFUSED);
        assertThat(log).containsExactly("reset: java.io.IOException: lost");
        lost = false;
        size(1);
        assertThat(sent()).contains("smaller");                           // the keys work again
    }

    /** The vendor needs no time, and still the dial is another one. */
    @Test public void aWholeResetWithoutAWaitBeginsTheDialAnewToo() {
        resetWaits = 0;
        opened(true, Kind.NONE);
        session.reset();
        assertThat(sent()).containsExactly("reset", "pause 0", "sizes").inOrder();
        assertThat(session.says()).isEqualTo(Says.RESET);
        assertThat(log).containsExactly("reset: size 7 of 7, lens 0");
    }

    @Test public void aResetAfterWhichTheVendorHasNoSizesLeavesThePlace() {
        opened(true, Kind.LENS);
        sizes = false;
        session.reset();
        assertThat(sent()).containsExactly("release null", "reset", "size", "to the place", "look").inOrder();
        assertThat(session.position()).isTrue();
        assertThat(session.size()).isNull();
    }

    @Test public void whileTheLensTravelsHomeItSaysSo() {
        opened(false, Kind.HEAD);
        place = ShiftIo.Place.of(LensSpot.UNKNOWN).says(Says.MOVES);
        session.reset();
        work();
        assertThat(session.says()).isEqualTo(Says.MOVES);
    }

    // ------------------------------------------------------------------ looks

    @Test public void aLookIsAskedForAgainOnceTheFirstIsDue() {
        opened(false, Kind.HEAD);
        pressed = ShiftIo.Place.SAME.again(300);
        session.shift(Way.UP, false);
        session.shift(Way.UP, false);                                     // in the same moment: one look will do
        work();
        assertThat(heard).containsExactly("LOOK 300");
        time += 300;
        session.shift(Way.UP, false);
        work();
        assertThat(heard).containsExactly("LOOK 300", "LOOK 300");
    }

    @Test public void aMoveThatGetsLostIsSaid() {
        opened(false, Kind.HEAD);
        lost = true;
        session.shift(Way.LEFT, false);
        work();
        assertThat(session.says()).isEqualTo(Says.REFUSED);
        assertThat(drawn).isEqualTo(1);
        session.release(Way.LEFT);
        session.due(Due.LOOK);
        work();
        assertThat(log).containsExactly("LEFT: java.io.IOException: lost", "stop: java.io.IOException: lost", "look: java.io.IOException: lost").inOrder();
    }

    @Test public void readsThatGetLostAreInTheLog() {
        opened(true, Kind.LENS);
        lost = true;
        session.due(Due.REST);
        work();
        session.turn();
        work();
        assertThat(log).containsExactly("after the move: java.io.IOException: lost", "look: java.io.IOException: lost",
                "page: java.io.IOException: lost", "look: java.io.IOException: lost").inOrder();
        assertThat(session.size()).isNotNull();                           // the last known one stays
    }

    // ------------------------------------------------------------------ the screen and the log

    @Test public void everythingThatIsNewIsDrawn() {
        open(true, Kind.NONE);
        assertThat(drawn).isEqualTo(1);
        size(1);
        work();
        assertThat(drawn).isEqualTo(2);
        session.reset();
        assertThat(drawn).isEqualTo(3);                                   // it waits
        work();
        assertThat(drawn).isEqualTo(4);                                   // and it is there
    }

    /** The words change with the key, and what the vendor says comes a moment later. */
    @Test public void bothPagesAreDrawnAtOnceAndWithTheAnswer() {
        opened(true, Kind.LENS);
        session.turn();
        assertThat(drawn).isEqualTo(1);
        work();
        assertThat(drawn).isEqualTo(3);                                   // the place, and the page
        session.turn();
        work();
        assertThat(drawn).isEqualTo(5);
        session.due(Due.REST);
        work();
        assertThat(drawn).isEqualTo(7);
    }

    @Test public void aPageWithoutSizesSaysSoOnTheScreen() {
        sizes = false;
        opened(true, Kind.DIGITAL);
        session.turn();
        assertThat(drawn).isEqualTo(1);
    }

    @Test public void theLogTellsTheSession() {
        open(true, Kind.LENS);
        assertThat(session.fine()).isFalse();
        session.toggleFine();
        session.toggleFine();
        size(1);
        work();
        size(-1);
        work();
        up = false;
        session.close(() -> { });
        assertThat(log).containsExactly("open: size 5 of 7, lens 1", "fine steps on", "fine steps off", "smaller: MOVED, size 4 of 7, lens 2",
                "bigger: MOVED, size 5 of 7, lens 1", "the closing calls wait for the next connection").inOrder();
    }

    @Test public void theLogTellsWhyNothingOpened() {
        rule = 7;
        open(true, Kind.NONE);
        rule = 0;
        opens = false;
        open(true, Kind.NONE);
        opens = true;
        sizes = false;
        open(true, Kind.LENS);
        assertThat(log).containsExactly("refused by a rule of the stock", "refused: the opening call did not arrive", "open: no sizes").inOrder();
    }

    /** What a projector does that leaves a part of the interface out: it ends where the call would begin. */
    @Test public void whatAnAdapterLeavesOutDoesNothing() throws Exception {
        ZoomIo bare = new ZoomIo() {
            @Override public boolean open(String who) { return true; }

            @Override public boolean close(String who, boolean moved) { return true; }

            @Override public boolean badReply(Throwable t) { return false; }
        };
        ZoomIo.Size s = size();
        assertThat(bare.press(s, 1).answer).isEqualTo(Answer.END);
        assertThat(bare.press(s, 1).size).isSameInstanceAs(s);
        assertThat(bare.lens()).isEqualTo(-1);
        assertThat(bare.reset()).isEqualTo(-1);
        assertThat(bare.page(true, s)).isSameInstanceAs(s);
        assertThat(bare.rested(s)).isSameInstanceAs(s);
        assertThat(s.at(0, 0).toString()).isEqualTo("size 7 of 7, lens 0");
        assertThat(new ZoomIo.Size(DIAL, 0, -1, 0, 0).toString()).isEqualTo("size 7 of 7");
        List<Way> ways = new ArrayList<>();
        ShiftIo steps = new ShiftIo() {
            @Override public Place press(Way way, boolean repeat) {
                ways.add(way);
                return Place.SAME.again(repeat ? 1 : 2);
            }

            @Override public Place look() { return Place.SAME; }
        };
        assertThat(steps.fine(Way.UP).again).isEqualTo(2);                // a small step is a press where there is none
        assertThat(steps.release(Way.UP)).isSameInstanceAs(ShiftIo.Place.SAME);
        assertThat(ways).containsExactly(Way.UP);
    }
}
