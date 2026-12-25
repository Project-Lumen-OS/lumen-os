// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;
import org.lumen.menu.PictureSpot;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.geometry.ShiftIo.Place;
import org.lumen.projector.geometry.ShiftIo.Says;
import org.lumen.projector.geometry.Way;

/** The screen shift: the picture is drawn where the vendor has it, and the head is a word, not a place. */
public final class PanTiltMoveTest {
    private final MovingVendor vendor = new MovingVendor();
    private final PanTiltMove page = new PanTiltMove(vendor.head, true);

    @Test
    public void thePictureStandsWhereItsCornersAre() {
        vendor.corners = new int[] {960, 0, 3840, 0, 3840, 1620, 960, 1620};
        vendor.free.add(PanTiltHal.LEFT);
        vendor.free.add(PanTiltHal.DOWN);
        PictureSpot s = page.spot(vendor.hal);
        assertThat(s.x(PictureSpot.TL)).isEqualTo(0.25f);
        assertThat(s.y(PictureSpot.BR)).isEqualTo(0.75f);
        assertThat(s.ways()).isEqualTo(PictureSpot.LEFT | PictureSpot.DOWN);
        assertThat(vendor.sent).isEmpty();                              // looking moves nothing
    }

    @Test
    public void aStepThatChangedNothingIsSeen() {
        PictureSpot before = page.spot(vendor.hal);
        assertThat(page.spot(vendor.hal).samePlace(before)).isTrue();
        vendor.corners = new int[] {0, 0, 3830, 0, 3830, 2160, 0, 2160};
        assertThat(page.spot(vendor.hal).samePlace(before)).isFalse();
        vendor.corners = null;
        PictureSpot unread = page.spot(vendor.hal);
        assertThat(unread.known()).isFalse();
        assertThat(unread.samePlace(unread)).isFalse();                // nothing is known, so nothing is said
    }

    @Test
    public void theProjectorTurnsOnlyWhenTheVendorTookTheCommand() throws Exception {
        assertThat(page.down(Way.RIGHT)).isEqualTo(PanTiltStep.HEAD);
        assertThat(page.turning()).isTrue();
        page.up(Way.RIGHT);
        assertThat(page.turning()).isFalse();
        vendor.refused.add("headMove[" + PanTiltHal.HEAD_UP + "]");
        assertThat(page.down(Way.UP)).isEqualTo(PanTiltStep.EDGE);
        assertThat(page.turning()).isFalse();
        assertThat(page.headMoving()).isTrue();                         // the stop still goes out
    }

    @Test
    public void aRepeatOfAnyArrowFeedsTheWatchdogOfTheHead() throws Exception {
        page.down(Way.RIGHT);
        assertThat(page.head().timer()).isEqualTo(HeldMotor.WATCHDOG_MS);
        page.down(Way.RIGHT);
        assertThat(page.head().timer()).isEqualTo(HeldMotor.WATCHDOG_MS);
        assertThat(vendor.sent.stream().filter(c -> c.startsWith("headMove")).count()).isEqualTo(1);
        page.head().timeUp();
        assertThat(vendor.sent).containsAtLeast("headMove[" + PanTiltHal.HEAD_STOP_PAN + "]", "headMove[" + PanTiltHal.HEAD_STOP_TILT + "]");
        assertThat(page.headMoving()).isFalse();
    }

    // ------------------------------------------------------------------ X50Move, the page of the screen

    private final X50Move screen = new X50Move(vendor.head, vendor.hal, true, line -> { });

    @Test
    public void aSessionPausesTheKeystoneAfterAMoveAndGivesItBack() throws Exception {
        screen.open("test");
        vendor.free.add(PanTiltHal.LEFT);
        screen.press(Way.LEFT, false);
        assertThat(screen.close("test", false)).isTrue();
        assertThat(vendor.sent).containsExactly("moveAkTriggerSet[false]", "kstPrepare[true, 1]", "translate[" + PanTiltHal.LEFT + ", false]",
                "moveAkTriggerSet[false]", "headMove[" + PanTiltHal.HEAD_STOP_PAN + "]", "headMove[" + PanTiltHal.HEAD_STOP_TILT + "]",
                "moveAkTriggerSet[true]", "kstPrepare[false, 1]").inOrder();
    }

    @Test
    public void whileTheHeadTurnsNothingIsReadAndNoFrameMoves() throws Exception {
        screen.open("test");
        Place p = screen.press(Way.RIGHT, false);
        assertThat(p.says).isEqualTo(Says.TURNS);
        assertThat(p.picture).isNull();
        assertThat(p.again).isGreaterThan(0L);                          // its timer may stop it without a key
        assertThat(screen.look().picture).isNull();
        assertThat(screen.release(Way.RIGHT).again).isEqualTo(0L);
        assertThat(screen.look().picture).isNotNull();
        assertThat(screen.look().says).isNotEqualTo(Says.TURNS);
    }

    @Test
    public void aStepThatMovedNothingAndTheEdgeAreSaid() throws Exception {
        screen.open("test");
        screen.look();
        vendor.free.add(PanTiltHal.DOWN);
        screen.press(Way.DOWN, false);
        assertThat(screen.look().says).isEqualTo(Says.REFUSED);
        screen.press(Way.DOWN, true);
        vendor.corners = new int[] {0, 10, 3830, 10, 3830, 2160, 0, 2160};
        assertThat(screen.look().says).isEqualTo(Says.NOTHING);
        vendor.free.clear();
        vendor.refused.add("headMove[" + PanTiltHal.HEAD_DOWN + "]");
        screen.press(Way.DOWN, true);
        assertThat(screen.look().says).isEqualTo(Says.EDGE);
    }
}
