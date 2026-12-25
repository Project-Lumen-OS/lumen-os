// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.ShiftIo.Says;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.geometry.ZoomIo.Answer;
import org.lumen.projector.geometry.ZoomIo.Press;
import org.lumen.projector.geometry.ZoomIo.Size;

/** What the zoom screen of an MT9681 projector sends: the stock's calls in the stock's order, the dial past its three parts, and every close. */
public final class Mt9681ZoomTest {
    private static final int SMALLER = 1, BIGGER = -1;
    private static final String SCREEN_OFF = "pushPullScreenState[0]";

    private final MovingVendor vendor = new MovingVendor();
    private final Mt9681Zoom zoom = new Mt9681Zoom(vendor.hal, line -> { });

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

    // ------------------------------------------------------------------ the two pages

    @Test public void eachPageTakesBackItsPreparation() throws Exception {
        Size s = opened();
        zoom.key(false);
        assertThat(zoom.page(true, s)).isSameInstanceAs(s);
        zoom.key(true);
        zoom.page(false, s);
        zoom.key(false);
        assertThat(vendor.sent).containsExactly("kstPrepare[true, 2]", "kstPrepare[false, 2]", "shiftPage[true]", "kstPrepare[true, 1]", "kstPrepare[false, 1]",
                "zoomFinish[]", "zoomStart[]", "shiftPage[false]", "kstPrepare[true, 2]").inOrder();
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
}
