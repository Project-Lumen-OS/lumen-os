// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.ShiftIo;
import org.lumen.projector.geometry.ShiftIo.Says;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.geometry.ZoomIo.Answer;
import org.lumen.projector.geometry.ZoomIo.Press;
import org.lumen.projector.geometry.ZoomIo.Size;

/** What the zoom screen of an MT9681 projector sends: the stock's calls in the stock's order, the dial past its three parts, and every close. */
public final class Mt9681ZoomTest {
    private static final int SMALLER = 1, BIGGER = -1, IN_A_GAME = 7;
    private static final String SCREEN_OFF = "pushPullScreenState[0]";

    private final MovingVendor vendor = new MovingVendor();
    private final List<String> log = new ArrayList<>();
    private final Mt9681Zoom zoom = new Mt9681Zoom(vendor.hal, IN_A_GAME, log::add);
    /** What the timer of the motor was set to, each time. */
    private final List<Long> timers = new ArrayList<>();

    @BeforeEach void theTimerOfTheApp() { zoom.timer(() -> timers.add(zoom.motor().timer())); }

    private Size opened() throws Exception {
        assertThat(zoom.open("test")).isTrue();
        Size s = zoom.size(null);
        vendor.sent.clear();
        return s;
    }

    private Size press(Size from, int dir, Answer answer) throws Exception {
        Press p = zoom.press(from, dir);
        assertThat(p.answer).isEqualTo(answer);
        return p.size;
    }

    @Test public void aGameAtTopSpeedKeepsItShut() {
        assertThat(zoom.refusal()).isEqualTo(0);
        vendor.speed = 3;
        assertThat(zoom.refusal()).isEqualTo(0);                          // chosen, and no game runs
        vendor.plays = true;
        assertThat(zoom.refusal()).isEqualTo(IN_A_GAME);
        assertThat(vendor.sent).isEmpty();
    }

    @Test public void theOpeningIsTheOneOfTheStock() throws Exception {
        vendor.tellsReads = true;
        zoom.open("test");
        Size s = zoom.size(null);
        assertThat(vendor.sent).containsExactly("pushPullScreenState[1]", "shiftKstAlgInfo[]", "shiftPage[false]", "zoomStart[]", "zoomRange[]", "zoomStep[]",
                "zoomQuery[12]", "zoomLimitStep[]", "zoomQuery[11]", "zoomQuery[13]").inOrder();
        assertThat(s.dial.last()).isEqualTo(19);                          // three limit positions, 0..10 of the lens, six digital steps
        assertThat(s.at).isEqualTo(6);
        assertThat(s.lens).isEqualTo(3);
        assertThat(s.ratio).isEqualTo(130);
        assertThat(s.limitRatio).isEqualTo(132);
    }

    /** One wrapper of the stock's per call: a lens shift call that fails does not keep the zoom shut. */
    @Test public void theZoomOpensWithoutTheCallsOfTheLensShift() throws Exception {
        vendor.lost.add("pushPullScreenState[1]");
        vendor.lost.add("shiftKstAlgInfo[]");
        vendor.lost.add("shiftPage[false]");
        assertThat(opened()).isNotNull();
    }

    @Test public void thePreparationGoesOutOnceBeforeTheFirstStep() throws Exception {
        Size s = opened();
        s = press(s, SMALLER, Answer.MOVED);
        press(s, SMALLER, Answer.MOVED);
        assertThat(vendor.sent).containsExactly("kstPrepare[true, 2]", "zoomOptical[4]", "zoomOptical[5]").inOrder();
        assertThat(GeometryOwed.owed(GeometryOwed.prepare(2))).isTrue();
    }

    @Test public void theDialGoesThroughItsThreePartsAndSendsNothingAtItsEnds() throws Exception {
        vendor.optical = 1;
        Size s = opened();
        zoom.key(false);
        vendor.sent.clear();
        for (int i = 0; i < 4; i++) s = press(s, BIGGER, Answer.MOVED);
        assertThat(s.at).isEqualTo(0);
        press(s, BIGGER, Answer.END);
        assertThat(vendor.sent).containsExactly("zoomOptical[0]", "zoomLimit[-1]", "zoomLimit[-2]", "zoomLimit[-3]").inOrder();
        vendor.sent.clear();
        s = press(s, SMALLER, Answer.MOVED);
        assertThat(vendor.sent).containsExactly("zoomLimit[-2]");
        vendor.limit = 0;
        vendor.optical = 9;
        vendor.sent.clear();
        for (int i = 0; i < 7; i++) s = press(s, SMALLER, Answer.MOVED);
        assertThat(s.at).isEqualTo(s.dial.last());
        assertThat(s.digital()).isTrue();
        press(s, SMALLER, Answer.END);
        assertThat(vendor.sent).containsExactly("zoomOptical[10]", "zoomDigital[1]", "zoomDigital[2]", "zoomDigital[3]", "zoomDigital[4]", "zoomDigital[5]",
                "zoomDigital[6]").inOrder();
    }

    /** Read from an X50 Ultra on 2026-11-14. A bound of 64 steps kept its screen shut. */
    @Test public void theDialOfAnX50UltraHas136Places() throws Exception {
        vendor.opticalMax = 94;
        vendor.digitalMax = 40;
        vendor.optical = 64;
        vendor.limits = 1;
        vendor.ratio = 207;
        Size s = opened();
        assertThat(s.dial.positions()).isEqualTo(136);
        assertThat(s.ratio).isEqualTo(207);
        press(s, SMALLER, Answer.MOVED);
        assertThat(vendor.sent).contains("zoomOptical[65]");
    }

    @Test public void withoutACountThereIsNoLimitPosition() throws Exception {
        vendor.limits = 0;
        vendor.optical = 0;
        vendor.tellsReads = true;
        Size s = zoom.size(null);
        assertThat(vendor.sent).containsNoneOf("zoomLimitStep[]", "zoomQuery[13]");
        press(s, BIGGER, Answer.END);
    }

    @Test public void aReversedDigitalRangeHasNoSteps() throws Exception {
        vendor.digitalMin = 6;
        vendor.digitalMax = 0;
        vendor.digital = 6;
        vendor.optical = 10;
        press(opened(), SMALLER, Answer.END);
        assertThat(vendor.sent).containsExactly("kstPrepare[true, 2]");
    }

    @Test public void answersThatMakeNoDialGiveNoSizesAndTheNextOpeningAsksAgain() throws Exception {
        Runnable[] bad = {() -> vendor.opticalMax = 201, () -> vendor.limit = -5, () -> vendor.limit = 1, () -> vendor.digital = 9, () -> vendor.lost.add("zoomStep[]"),
                () -> vendor.lost.add("zoomStart[]")};
        for (Runnable b : bad) {
            b.run();
            assertThat(opened()).isNull();
            vendor.opticalMax = 10;
            vendor.limit = vendor.digital = 0;
            vendor.lost.clear();
            assertThat(zoom.close("test", false)).isTrue();
            assertThat(vendor.sent).containsExactly("zoomFinish[]", SCREEN_OFF).inOrder();
            assertThat(opened()).isNotNull();
            zoom.close("test", false);
        }
    }

    /** The bounds are those of the calls themselves: what still fits is a dial, one step more is none. */
    @Test public void theLargestDialThatTheCallsCanTake() throws Exception {
        vendor.opticalMax = Mt9681Zoom.MAX_OPTICAL;
        vendor.limits = Mt9681Zoom.MAX_LIMIT;
        vendor.digitalMin = -Mt9681Zoom.MAX_DIGITAL;
        vendor.digitalMax = Mt9681Zoom.MAX_DIGITAL;
        assertThat(opened().dial.positions()).isEqualTo(16 + 201 + 400);
        zoom.close("test", false);
        vendor.limits = Mt9681Zoom.MAX_LIMIT + 1;
        assertThat(opened().dial.limit()).isEqualTo(0);
        zoom.close("test", false);
        vendor.opticalMax = vendor.optical = vendor.digitalMin = 0;
        vendor.digitalMax = 6;
        vendor.limits = 3;
        assertThat(opened().dial.positions()).isEqualTo(3 + 1 + 6);           // a lens without a step of its own
    }

    /** Such an answer sends nothing, and the screen knows that it was one: it stays and asks again, where a dead vendor closes it. */
    @Test public void anAnswerThatMakesNoDialIsABadReply() throws Exception {
        Runnable[] bad = {() -> vendor.empty.add("zoomRange[]"), () -> vendor.empty.add("zoomStep[]"), () -> vendor.opticalMax = 201, () -> vendor.digitalMax = 201,
                () -> vendor.digitalMin = -201};
        Size s = opened();
        zoom.key(false);
        vendor.sent.clear();
        for (Runnable b : bad) {
            b.run();
            assertThat(zoom.badReply(assertThrows(Exception.class, () -> zoom.press(s, SMALLER)))).isTrue();
            vendor.empty.clear();
            vendor.opticalMax = 10;
            vendor.digitalMin = 0;
            vendor.digitalMax = 6;
        }
        vendor.lost.add("zoomStep[]");
        assertThat(zoom.badReply(assertThrows(Exception.class, () -> zoom.press(s, SMALLER)))).isFalse();
        assertThat(vendor.sent).isEmpty();
    }

    @Test public void aReadThatFailsBetweenTwoPressesSendsNothing() throws Exception {
        Size s = opened();
        zoom.key(false);
        vendor.sent.clear();
        vendor.digital = 9;
        assertThrows(IllegalStateException.class, () -> zoom.press(s, SMALLER));
        assertThat(vendor.sent).isEmpty();
    }

    @Test public void aRefusedStepIsNoStep() throws Exception {
        vendor.refused.add("zoomOptical[4]");
        assertThat(press(opened(), SMALLER, Answer.REFUSED).at).isEqualTo(6);
    }

    // ------------------------------------------------------------------ the end

    @Test public void theEndIsTheOneOfTheStock() throws Exception {
        press(opened(), SMALLER, Answer.MOVED);
        vendor.sent.clear();
        assertThat(zoom.lens()).isEqualTo(4);
        assertThat(zoom.close("test", true)).isTrue();
        assertThat(vendor.sent).containsExactly("shiftProMode[]", "zoomAutoFocus[]", "zoomFinish[]", "kstPrepare[false, 2]", SCREEN_OFF).inOrder();
        vendor.sent.clear();
        assertThat(zoom.close("test", false)).isTrue();
        assertThat(vendor.sent).isEmpty();
    }

    @Test public void oneCallThatGotLostHoldsUpNoOther() throws Exception {
        press(opened(), SMALLER, Answer.MOVED);
        vendor.sent.clear();
        vendor.lost.add("zoomFinish[]");
        vendor.lost.add("shiftProMode[]");
        assertThat(zoom.close("test", true)).isFalse();
        assertThat(vendor.sent).containsExactly("shiftProMode[]", "zoomFinish[]", "kstPrepare[false, 2]", SCREEN_OFF).inOrder();
        assertThat(GeometryOwed.owed(GeometryOwed.ZOOM)).isTrue();
        assertThat(GeometryOwed.owed(GeometryOwed.SCREEN)).isFalse();
    }

    /** After a crash nobody would close what the disk does not know of. */
    @Test public void whatCannotBeWrittenDownIsNotOpened() throws Exception {
        vendor.diskFull = true;
        assertThat(zoom.open("test")).isFalse();
        assertThat(vendor.sent).isEmpty();
        vendor.diskFull = false;
        assertThat(zoom.open("test")).isTrue();
        vendor.sent.clear();
        vendor.diskFull = true;
        assertThat(zoom.size(null)).isNull();
        assertThat(vendor.sent).isEmpty();
        vendor.diskFull = false;
        assertThat(zoom.size(null)).isNotNull();
        vendor.sent.clear();
        vendor.diskFull = true;
        assertThrows(OwedCalls.NotKept.class, () -> zoom.key(false));
        assertThat(vendor.sent).isEmpty();
        vendor.diskFull = false;
        zoom.key(false);
        assertThat(vendor.sent).containsExactly("kstPrepare[true, 2]");
    }

    /** Each of the two pages has its own preparation, and the one that did not go back is told. */
    @Test public void aPreparationThatStaysIsNoGoodEnd() throws Exception {
        for (int page = 1; page <= 2; page++) {
            opened();
            zoom.key(false);
            zoom.key(true);
            vendor.lost.add("kstPrepare[false, " + page + "]");
            assertThat(zoom.close("test", false)).isFalse();
            assertThat(vendor.sent).containsAtLeast("kstPrepare[false, 2]", "kstPrepare[false, 1]", SCREEN_OFF).inOrder();
            assertThat(GeometryOwed.owed(GeometryOwed.prepare(page))).isTrue();
            assertThat(GeometryOwed.owed(GeometryOwed.prepare(3 - page))).isFalse();
            vendor.lost.clear();
            vendor.process();
        }
    }

    /** What a report of a user has of the lens. */
    @Test public void whatWasSentAndWhatGotLostIsInTheLog() throws Exception {
        Size s = opened();
        press(s, SMALLER, Answer.MOVED);
        assertThat(log).containsExactly("OPTICAL(4) -> 0");
        vendor.lost.add("zoomStep[]");
        assertThat(zoom.lens()).isEqualTo(-1);
        vendor.lost.add("zoomFinish[]");
        zoom.close("test", false);
        assertThat(log.subList(1, 3)).containsExactly("98: java.io.IOException: lost", "94: java.io.IOException: lost").inOrder();
        assertThat(opened()).isNull();
        assertThat(log.get(3)).startsWith("no sizes: ");
    }

    // ------------------------------------------------------------------ the two pages

    @Test public void eachPageTakesBackItsPreparation() throws Exception {
        Size s = opened();
        zoom.key(false);
        assertThat(zoom.page(true, s)).isSameInstanceAs(s);
        zoom.key(true);
        assertThat(zoom.page(false, s).at).isEqualTo(6);
        zoom.key(false);
        assertThat(vendor.sent).containsExactly("kstPrepare[true, 2]", "kstPrepare[false, 2]", "shiftPage[true]", "kstPrepare[true, 1]", "kstPrepare[false, 1]",
                "zoomFinish[]", "zoomStart[]", "shiftPage[false]", "kstPrepare[true, 2]").inOrder();
    }

    /** The Dangbei S9 has no flag for the page. The vendor would lay the compensation of the lens on the corners from before the digital zoom. */
    @Test public void withoutTheFlagTheVendorReadsTheCornersAnewAsThePageTurns() throws Exception {
        vendor.refused.add("shiftPage[true]");
        Size s = opened();
        zoom.page(true, s);
        assertThat(vendor.sent).containsExactly("shiftPage[true]", "shiftKstAlgInfo[]").inOrder();
    }

    @Test public void aHeldArrowRunsTheLensUntilItIsUp() throws Exception {
        opened();
        zoom.press(Way.UP, false);
        zoom.press(Way.UP, true);
        vendor.movesV = true;
        assertThat(zoom.look().says).isEqualTo(Says.MOVES);
        assertThat(zoom.look().again).isGreaterThan(0L);
        vendor.movesV = false;
        assertThat(zoom.release(Way.UP).again).isEqualTo(0L);
        assertThat(zoom.release(Way.UP).again).isLessThan(0L);            // nothing runs, nothing to look for
        assertThat(vendor.sent).containsExactly("kstPrepare[true, 1]", "shiftMove[1]", "shiftMove[5]", "shiftCompensation[]").inOrder();
        zoom.look();
        assertThat(zoom.look().again).isLessThan(0L);                     // it coasts no longer
    }

    /** The motor has no timeout of its own: each call that touches it sets the watchdog anew, also one that failed. */
    @Test public void theWatchdogFollowsEveryCallOfTheMotor() throws Exception {
        opened();
        ShiftIo.Place held = zoom.press(Way.UP, false);
        assertThat(held.again).isEqualTo(LensFollow.EVERY_MS);
        assertThat(zoom.press(Way.UP, true)).isSameInstanceAs(ShiftIo.Place.SAME);
        assertThat(timers).containsExactly(HeldMotor.WATCHDOG_MS, HeldMotor.WATCHDOG_MS);
        vendor.lost.add("shiftMove[5]");
        assertThrows(IOException.class, () -> zoom.release(Way.UP));
        assertThat(timers.remove(2)).isEqualTo(HeldMotor.RETRY_MS);
        zoom.press(Way.UP, true);                                         // a repeat does not put off the stop that is due again
        assertThat(timers).hasSize(2);
        assertThrows(IOException.class, () -> zoom.press(Way.DOWN, false));
        assertThat(timers.remove(2)).isEqualTo(HeldMotor.RETRY_MS);
        vendor.lost.clear();
        zoom.fine(Way.RIGHT);
        assertThat(timers.remove(2)).isEqualTo(-1L);
        zoom.press(Way.UP, false);
        zoom.page(false, null);
        assertThat(timers).containsExactly(HeldMotor.WATCHDOG_MS, HeldMotor.WATCHDOG_MS, HeldMotor.WATCHDOG_MS, -1L).inOrder();
    }

    /** The remote went away with the key held: the watchdog stops the lens, and the screen still shows where it comes to rest. */
    @Test public void aLensThatTheWatchdogStoppedIsFollowedToItsRest() throws Exception {
        opened();
        zoom.press(Way.UP, false);
        zoom.look();
        vendor.sent.clear();
        zoom.timeUp();
        assertThat(vendor.sent).containsExactly("shiftMove[5]", "shiftCompensation[]").inOrder();
        assertThat(zoom.look().again).isEqualTo(LensFollow.EVERY_MS);
        assertThat(zoom.look().again).isLessThan(0L);
    }

    /** The same for the key that is let go: it may coast. */
    @Test public void aLensIsReadTwiceAfterItsKeyIsUp() throws Exception {
        opened();
        zoom.press(Way.UP, false);
        zoom.look();
        zoom.release(Way.UP);
        assertThat(zoom.look().again).isEqualTo(LensFollow.EVERY_MS);
        assertThat(zoom.look().again).isLessThan(0L);
    }

    @Test public void theScreenSaysWhatBecameOfAnArrow() throws Exception {
        opened();
        assertThat(zoom.look().says).isEqualTo(Says.NOTHING);
        zoom.press(Way.RIGHT, false);
        vendor.horizontal = "0,0.5";
        assertThat(zoom.look().says).isEqualTo(Says.MOVES);
        vendor.refused.add("shiftMove[3]");
        zoom.press(Way.LEFT, false);                                       // the way it went before says nothing for this one
        assertThat(zoom.look().says).isEqualTo(Says.REFUSED);
        zoom.release(Way.LEFT);
        zoom.reset();
        assertThat(zoom.look().says).isEqualTo(Says.NOTHING);
        vendor.horizontal = "0,1";
        zoom.look();
        zoom.press(Way.RIGHT, false);
        assertThat(zoom.look().says).isEqualTo(Says.EDGE);
        vendor.horizontal = null;
        assertThat(zoom.look().says).isEqualTo(Says.UNKNOWN);
    }

    @Test public void theResetOfThePlaceAloneForgetsTheArrowToo() throws Exception {
        opened();
        vendor.refused.add("shiftMove[3]");
        zoom.press(Way.LEFT, false);
        assertThat(zoom.look().says).isEqualTo(Says.REFUSED);
        zoom.release(Way.LEFT);
        zoom.home();
        assertThat(zoom.look().says).isEqualTo(Says.NOTHING);
    }

    @Test public void aSmallStepThatIsRefusedIsSaidToo() throws Exception {
        opened();
        zoom.look();
        zoom.press(Way.RIGHT, false);
        vendor.horizontal = "0,0.5";
        zoom.look();
        vendor.refused.add("shiftSteps[21, 20]");
        zoom.fine(Way.RIGHT);
        assertThat(log).isEmpty();
        assertThat(zoom.look().says).isEqualTo(Says.REFUSED);
        vendor.horizontal = "0,1";
        ShiftIo.Place not = zoom.fine(Way.RIGHT);
        assertThat(not.rests).isEqualTo(ShiftIo.Place.NEVER);
        assertWithMessage("the screen looks at once why").that(not.again).isEqualTo(0L);
        assertThat(log).containsExactly("fine RIGHT: at the end or from an unknown place, nothing sent");
    }

    /** Somebody else has moved the lens in the meantime, a stored position for example. That is no move of now. */
    @Test public void aLensThatStandsElsewhereAtTheNextOpeningDoesNotMove() throws Exception {
        Size s = opened();
        zoom.look();
        zoom.close("test", false);
        vendor.horizontal = "0,0.4";
        opened();
        assertThat(zoom.look().says).isEqualTo(Says.NOTHING);
        vendor.horizontal = "0,0.7";
        zoom.page(true, s);
        assertThat(zoom.look().says).isEqualTo(Says.NOTHING);
    }

    @Test public void smallStepsGetOneCompensationOnceTheKeysRest() throws Exception {
        Size s = opened();
        assertThat(zoom.fine(Way.RIGHT).rests).isGreaterThan(0L);
        zoom.fine(Way.RIGHT);
        assertThat(zoom.rested(s)).isSameInstanceAs(s);
        zoom.rested(s);
        assertThat(vendor.sent).containsExactly("kstPrepare[true, 1]", "shiftSteps[21, 20]", "shiftSteps[21, 20]", "shiftCompensation[]").inOrder();
    }

    @Test public void theResetIsTheWholeOneAndTheLensIsFollowedHome() throws Exception {
        opened();
        assertThat(zoom.reset()).isEqualTo(500L);
        assertThat(vendor.sent).containsExactly("keystoneReset[]", "keystoneMode[]", "keystoneLowDefault[]", "zoomHome[]", "lensShiftHome[]").inOrder();
        vendor.sent.clear();
        zoom.size(null);
        assertThat(vendor.sent).containsExactly("zoomFinish[]", "zoomStart[]").inOrder();
        for (int i = 1; i < LensFollow.AFTER_A_RESET; i++) assertThat(zoom.look().again).isGreaterThan(0L);
        assertThat(zoom.look().again).isLessThan(0L);
    }

    /** The page of the lens shift alone, as the stock of the Dangbei has it: no size, no zoom session, and its reset leaves the keystone and the zoom as they are. */
    @Test public void theLensShiftOnAPageOfItsOwn() throws Exception {
        zoom.open("test");
        assertThat(zoom.page(true, null)).isNull();
        zoom.press(Way.LEFT, false);
        zoom.release(Way.LEFT);
        assertThat(zoom.home()).isLessThan(0L);
        for (int i = 1; i < LensFollow.AFTER_A_RESET; i++) assertThat(zoom.look().again).isGreaterThan(0L);
        assertThat(zoom.look().says).isEqualTo(Says.NOTHING);
        assertThat(zoom.close("test", false)).isTrue();
        assertThat(vendor.sent).containsExactly("pushPullScreenState[1]", "shiftKstAlgInfo[]", "shiftPage[false]", "shiftPage[true]", "kstPrepare[true, 1]", "shiftMove[3]", "shiftMove[5]",
                "shiftCompensation[]", "lensShiftHome[]", "kstPrepare[false, 1]", SCREEN_OFF).inOrder();
    }
}
