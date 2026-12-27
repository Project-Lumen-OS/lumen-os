// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.lumen.projector.parts.pantilt.PanTiltHal;
import org.lumen.projector.parts.pantilt.PanTiltMove;
import org.lumen.projector.parts.zoom.MovingVendor;
import org.lumen.projector.parts.zoom.Mt9681Zoom;
import org.lumen.projector.parts.zoom.ZoomHal;

import java.io.IOException;

import org.junit.jupiter.api.Test;

/** A page of an MT9681 projector whose process dies: the next one stops the motors and closes what is open, once. */
public final class GeometryOwedTest {
    private static final String RESUME = "moveAkTriggerSet[true]", SCREEN_OFF = "pushPullScreenState[0]";

    private final MovingVendor vendor = new MovingVendor();

    /** What the next process sends at its start. */
    private int restart() {
        vendor.sent.clear();
        vendor.process();
        return GeometryOwed.settle(vendor.hal, vendor.parts());
    }

    private Mt9681Zoom zoom() throws Exception {
        Mt9681Zoom z = new Mt9681Zoom(vendor.hal, 1, line -> { });
        z.open("test");
        z.size(null);
        return z;
    }

    @Test
    public void aLensPageLeavesNothingWhenItCloses() throws Exception {
        Mt9681Zoom z = zoom();
        z.key(false);
        z.press(Way.UP, false);
        z.release(Way.UP);
        z.close("test", false);
        assertThat(restart()).isEqualTo(0);
        assertThat(vendor.sent).isEmpty();
    }

    @Test
    public void aLensPageThatDiedIsClosedWithTheMotorFirst() throws Exception {
        Mt9681Zoom z = zoom();
        z.key(false);
        z.press(Way.UP, false);
        restart();
        assertThat(vendor.sent).containsExactly("shiftMove[" + ZoomHal.SHIFT_STOP + "]", "shiftCompensation[]", "zoomFinish[]",
                "kstPrepare[false, 1]", "kstPrepare[false, 2]", SCREEN_OFF).inOrder();
        assertThat(restart()).isEqualTo(0);
        assertThat(vendor.sent).isEmpty();
    }

    /** The manual focus runs until its stop, as the lens does, and it goes first: the picture is what the user looks at. */
    @Test
    public void aFocusMotorThatADeadProcessLeftRunningIsStoppedFirst() {
        GeometryOwed.owe(GeometryOwed.SHIFT);
        GeometryOwed.owe(GeometryOwed.FOCUS);
        assertThat(restart()).isEqualTo(0);
        assertThat(vendor.sent).containsExactly("manualFocus[" + GeometryHal.FOCUS_STOP + "]", "shiftMove[" + ZoomHal.SHIFT_STOP + "]", "shiftCompensation[]").inOrder();
        restart();
        assertThat(vendor.sent).isEmpty();
    }

    /** Without it the keystone after a move stayed off until the next reboot. */
    @Test
    public void aDisplacementPageThatDiedStopsTheHeadAndResumesTheKeystone() throws Exception {
        PanTiltMove page = new PanTiltMove(vendor.head, PanTiltMove.Head.PANS);
        page.open();
        page.down(Way.LEFT);
        restart();
        assertThat(vendor.sent).containsExactly("headMove[" + PanTiltHal.HEAD_STOP_PAN + "]", "headMove[" + PanTiltHal.HEAD_STOP_TILT + "]",
                "kstPrepare[false, 1]", RESUME).inOrder();
    }

    @Test
    public void aCloseThatTheVendorDidNotTakeIsSentOnceMore() throws Exception {
        zoom();
        vendor.lost.add(SCREEN_OFF);
        assertThat(restart()).isEqualTo(1);
        assertThat(vendor.sent).containsExactly("zoomFinish[]", SCREEN_OFF).inOrder();
        vendor.lost.clear();
        vendor.sent.clear();
        assertThat(GeometryOwed.settle(vendor.hal, vendor.parts())).isEqualTo(0);
        assertThat(vendor.sent).containsExactly(SCREEN_OFF);
    }

    /** The level angles of the menu and a page both pause it; the first that closes must not switch it on under the other. */
    @Test
    public void theKeystoneAfterAMoveResumesWithTheLastOneThatPausedIt() throws Exception {
        GeometrySequences.AngleWatch angles = new GeometrySequences.AngleWatch(vendor.hal);
        PanTiltMove page = new PanTiltMove(vendor.head, PanTiltMove.Head.PANS);
        angles.start();
        page.open();
        angles.stop();
        assertThat(vendor.sent).doesNotContain(RESUME);
        page.close();
        assertThat(vendor.sent).contains(RESUME);
        vendor.sent.clear();
        page.open();
        angles.start();
        page.close();
        assertThat(vendor.sent).doesNotContain(RESUME);
        angles.stop();
        assertThat(vendor.sent).contains(RESUME);
    }

    /** The three tries of a start can all fail, and then the mark is there for as long as the process lives. */
    @Test
    public void aPauseThatADeadProcessLeftDoesNotKeepTheKeystoneOffAfterTheNextPage() throws Exception {
        GeometrySequences.AngleWatch angles = new GeometrySequences.AngleWatch(vendor.hal);
        PanTiltMove page = new PanTiltMove(vendor.head, PanTiltMove.Head.PANS);
        angles.start();
        vendor.lost.add(RESUME);
        assertThat(restart()).isEqualTo(1);
        vendor.lost.clear();
        vendor.sent.clear();
        page.open();
        page.close();
        assertThat(vendor.sent).contains(RESUME);
        assertThat(restart()).isEqualTo(0);
        assertThat(vendor.sent).isEmpty();

        page.open();
        vendor.lost.add(RESUME);
        assertThat(restart()).isEqualTo(1);
        vendor.lost.clear();
        vendor.sent.clear();
        angles = new GeometrySequences.AngleWatch(vendor.hal);
        angles.start();
        angles.stop();
        assertThat(vendor.sent).contains(RESUME);
    }

    @Test
    public void aResumeThatGotLostIsMadeUpForByTheNextPage() throws Exception {
        GeometrySequences.AngleWatch angles = new GeometrySequences.AngleWatch(vendor.hal);
        PanTiltMove page = new PanTiltMove(vendor.head, PanTiltMove.Head.PANS);
        angles.start();
        vendor.lost.add(RESUME);
        assertThrows(IOException.class, angles::stop);
        vendor.lost.clear();
        vendor.sent.clear();
        page.open();
        page.close();
        assertThat(vendor.sent).contains(RESUME);
        vendor.sent.clear();
        assertThat(restart()).isEqualTo(0);
        assertThat(vendor.sent).isEmpty();
    }

    @Test
    public void bothPausesOfADeadProcessAreResumedOnce() {
        GeometryOwed.owe(GeometryOwed.ANGLES_AK);
        GeometryOwed.owe(GeometryOwed.MOVE_AK);
        restart();
        assertThat(vendor.sent).containsExactly(RESUME);
        restart();
        assertThat(vendor.sent).isEmpty();
    }

    /** A crash would leave the user's keystone off for good, so it goes on under the page, and the page sends nothing for it. */
    @Test
    public void withoutItsMarkTheKeystoneAfterAMoveIsNotPaused() throws Exception {
        vendor.diskFull = true;
        GeometrySequences.AngleWatch angles = new GeometrySequences.AngleWatch(vendor.hal);
        PanTiltMove page = new PanTiltMove(vendor.head, PanTiltMove.Head.PANS);
        angles.start();
        page.open();
        page.close();
        angles.stop();
        assertThat(vendor.sent).doesNotContain(RESUME);
        assertThat(vendor.sent).doesNotContain(RESUME.replace("true", "false"));
        assertThrows(OwedCalls.NotKept.class, () -> page.down(Way.LEFT));
        vendor.diskFull = false;
        page.open();
        page.close();
        assertWithMessage("a refused pause holds nothing").that(vendor.sent).contains(RESUME);
    }

    @Test
    public void aPageThatOpenedInThisProcessClosesItself() throws Exception {
        zoom();
        vendor.process();
        zoom();
        vendor.sent.clear();
        GeometryOwed.settle(vendor.hal, vendor.parts());
        assertThat(vendor.sent).isEmpty();
    }

    @Test
    public void aHeadWhoseStopGotLostIsStoppedByTheNextProcess() throws Exception {
        PanTiltMove page = new PanTiltMove(vendor.head, PanTiltMove.Head.PANS);
        page.down(Way.UP);
        vendor.lost.add("headMove[" + PanTiltHal.HEAD_STOP_TILT + "]");
        assertThrows(IOException.class, () -> page.up(Way.UP));
        assertThat(page.headMoving()).isTrue();
        vendor.lost.clear();
        restart();
        assertThat(vendor.sent).contains("headMove[" + PanTiltHal.HEAD_STOP_TILT + "]");
    }
}
