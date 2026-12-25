// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;
import org.lumen.menu.PictureSpot;
import org.lumen.projector.geometry.HeldMotor;

/** The displacement page: the picture is drawn where the vendor has it, and the head is a word, not a place. */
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
        assertThat(page.down(PanTiltMove.KEY_RIGHT)).isEqualTo(PanTiltStep.HEAD);
        assertThat(page.turning()).isTrue();
        page.up(PanTiltMove.KEY_RIGHT);
        assertThat(page.turning()).isFalse();
        vendor.refused.add("headMove[" + PanTiltHal.HEAD_UP + "]");
        assertThat(page.down(PanTiltMove.KEY_UP)).isEqualTo(PanTiltStep.EDGE);
        assertThat(page.turning()).isFalse();
        assertThat(page.headMoving()).isTrue();                         // the stop still goes out
    }

    @Test
    public void aRepeatOfAnyArrowFeedsTheWatchdogOfTheHead() throws Exception {
        page.down(PanTiltMove.KEY_RIGHT);
        assertThat(page.head().timer()).isEqualTo(HeldMotor.WATCHDOG_MS);
        page.down(PanTiltMove.KEY_RIGHT);
        assertThat(page.head().timer()).isEqualTo(HeldMotor.WATCHDOG_MS);
        assertThat(vendor.sent.stream().filter(c -> c.startsWith("headMove")).count()).isEqualTo(1);
        page.head().timeUp();
        assertThat(vendor.sent).containsAtLeast("headMove[" + PanTiltHal.HEAD_STOP_PAN + "]", "headMove[" + PanTiltHal.HEAD_STOP_TILT + "]");
        assertThat(page.headMoving()).isFalse();
    }
}
