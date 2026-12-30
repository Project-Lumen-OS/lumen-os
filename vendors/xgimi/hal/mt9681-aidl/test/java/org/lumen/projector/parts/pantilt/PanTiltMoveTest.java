// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.pantilt;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.menu.PictureSpot;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.geometry.ShiftIo;
import org.lumen.projector.geometry.ShiftIo.Place;
import org.lumen.projector.geometry.ShiftIo.Says;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.parts.zoom.MovingVendor;

/** The screen shift: the picture is drawn where the vendor has it, and the head is a word, not a place. */
public final class PanTiltMoveTest {
    private final MovingVendor vendor = new MovingVendor();
    private final PanTiltMove page = new PanTiltMove(vendor.head, PanTiltMove.Head.PANS);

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

    /** One way that the vendor does not answer is closed. The picture and the other ways are shown all the same. */
    @Test
    public void aWayWithoutAnAnswerIsClosed() {
        vendor.free.add(PanTiltHal.UP);
        vendor.free.add(PanTiltHal.RIGHT);
        vendor.lost.add("translate[" + PanTiltHal.RIGHT + ", true]");
        PictureSpot s = page.spot(vendor.hal);
        assertThat(s.known()).isTrue();
        assertThat(s.ways()).isEqualTo(PictureSpot.UP);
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

    // ------------------------------------------------------------------ the order of the calls
    private static final String PAUSE = "moveAkTriggerSet[false]", RESUME = "moveAkTriggerSet[true]", ENTER = "kstPrepare[true, 1]", LEAVE = "kstPrepare[false, 1]",
            STOP_PAN = "headMove[" + PanTiltHal.HEAD_STOP_PAN + "]", STOP_TILT = "headMove[" + PanTiltHal.HEAD_STOP_TILT + "]", TURN_UP = "headMove[" + PanTiltHal.HEAD_UP + "]";

    private List<String> sent() {
        List<String> out = new ArrayList<>(vendor.sent);
        vendor.sent.clear();
        return out;
    }

    /** The picture goes first and the head after it, and the vendor's keystone after a move sleeps while the picture goes. */
    @Test
    public void thePictureGoesToItsEdgeAndThenTheHeadTurns() throws Exception {
        page.open();
        assertThat(sent()).containsExactly(PAUSE);
        vendor.free.add(PanTiltHal.UP);
        assertThat(page.down(Way.UP)).isEqualTo(PanTiltStep.SHIFTED);
        assertThat(sent()).containsExactly(ENTER, "translate[" + PanTiltHal.UP + ", false]", PAUSE).inOrder();
        vendor.free.clear();
        assertThat(page.down(Way.UP)).isEqualTo(PanTiltStep.HEAD);
        assertThat(sent()).containsExactly(RESUME, TURN_UP).inOrder();
        assertThat(page.down(Way.UP)).isEqualTo(PanTiltStep.EDGE);
        assertThat(sent()).isEmpty();
        page.up(Way.UP);
        assertThat(sent()).containsExactly(STOP_TILT);
        page.up(Way.LEFT);
        assertWithMessage("each arrow stops its axis, as the stock does").that(sent()).containsExactly(STOP_PAN);
        page.close();
        assertThat(sent()).containsExactly(STOP_PAN, STOP_TILT, RESUME, LEAVE).inOrder();
        page.close();
        assertWithMessage("a second close").that(sent()).containsExactly(STOP_PAN, STOP_TILT).inOrder();
    }

    @Test
    public void aPageWithoutAnArrowPreparesNothing() throws Exception {
        page.open();
        page.close();
        assertThat(sent()).containsNoneOf(ENTER, LEAVE);
    }

    @Test
    public void aHeadThatOnlyTiltsNeverPans() throws Exception {
        PanTiltMove tilts = new PanTiltMove(vendor.head, PanTiltMove.Head.TILTS);
        assertThat(tilts.down(Way.LEFT)).isEqualTo(PanTiltStep.EDGE);
        assertThat(tilts.down(Way.RIGHT)).isEqualTo(PanTiltStep.EDGE);
        assertThat(sent()).containsExactly(ENTER);
        assertThat(tilts.down(Way.DOWN)).isEqualTo(PanTiltStep.HEAD);
        assertThat(sent()).containsExactly("headMove[" + PanTiltHal.HEAD_DOWN + "]");
    }

    /** Every model of today: the picture goes as far as the panel does, and nothing is ever sent to a head that is not there. */
    @Test
    public void withoutAHeadTheEdgeIsTheEnd() throws Exception {
        PanTiltShift panel = new PanTiltShift(vendor.head, vendor.hal, PanTiltMove.Head.NONE, IN_A_GAME, log::add);
        panel.open("test");
        vendor.free.add(PanTiltHal.LEFT);
        panel.press(Way.LEFT, false);
        assertThat(panel.look().says).isEqualTo(Says.NOTHING);
        panel.release(Way.LEFT);
        vendor.free.clear();
        for (Way way : Way.values()) {
            panel.press(way, false);
            assertWithMessage("" + way).that(panel.look().says).isEqualTo(Says.EDGE);
            panel.release(way);
        }
        panel.release(null);
        assertThat(panel.motor().moving()).isFalse();
        assertThat(panel.close("test", false)).isTrue();
        assertThat(sent()).containsExactly(PAUSE, ENTER, "translate[" + PanTiltHal.LEFT + ", false]", PAUSE, RESUME, LEAVE).inOrder();
        assertThat(log).isEmpty();
    }

    /** An earlier version told a stand that is moved by hand to turn and died in the middle: its stop went to nobody and kept the motors taken for two minutes. */
    @Test
    public void theStopThatAnEarlierVersionOwesIsPaidWithoutAHead() throws Exception {
        page.down(Way.LEFT);
        vendor.process();
        sent();
        assertThat(GeometryOwed.owed(GeometryOwed.HEAD)).isTrue();
        assertThat(GeometryOwed.settle(vendor.hal, PanTiltMove.owed(null))).isEqualTo(0);
        assertThat(GeometryOwed.owed(GeometryOwed.HEAD)).isFalse();
        assertThat(sent().toString()).doesNotContain("headMove");
    }

    /** Right is held and up is tapped on top: the head must not go on to the right with nobody at the key. */
    @Test
    public void aSecondArrowOnTopStopsWhatTurns() throws Exception {
        page.down(Way.RIGHT);
        sent();
        assertThat(page.down(Way.UP)).isEqualTo(PanTiltStep.EDGE);
        assertThat(sent()).isEmpty();
        page.up(Way.UP);
        assertThat(page.headMoving()).isFalse();
        assertThat(sent()).containsExactly(STOP_TILT, STOP_PAN).inOrder();
        page.up(Way.RIGHT);
        assertThat(sent()).containsExactly(STOP_PAN);
        page.down(Way.UP);
        page.up(Way.LEFT);
        assertThat(sent()).containsExactly(TURN_UP, STOP_PAN, STOP_TILT).inOrder();
    }

    @Test
    public void aStopThatGotLostIsSentAgainAndTheOtherOneGoesOutAnyway() throws Exception {
        page.open();
        page.down(Way.RIGHT);
        sent();
        vendor.lost.add(STOP_PAN);
        assertThrows(IOException.class, () -> page.up(Way.RIGHT));
        assertThat(sent()).containsExactly(STOP_PAN);
        assertThat(page.headMoving()).isTrue();
        assertThat(page.head().timer()).isEqualTo(HeldMotor.RETRY_MS);
        assertThrows(IOException.class, page::stopHead);
        assertThat(sent()).containsExactly(STOP_PAN, STOP_TILT).inOrder();
        assertThrows(IOException.class, page::close);
        assertWithMessage("and the keystone is given back").that(sent()).containsExactly(STOP_PAN, STOP_TILT, RESUME, LEAVE).inOrder();
        vendor.lost.clear();
        page.head().timeUp();
        assertThat(sent()).containsExactly(STOP_PAN, STOP_TILT).inOrder();
        assertThat(page.headMoving()).isFalse();
        assertThat(page.head().timer()).isLessThan(0L);
    }

    /** Whatever gets lost at the end, the vendor hears that the page is gone, and nobody owes it that word any more. */
    @Test
    public void aLostCallAtTheEndHoldsUpNoOther() throws Exception {
        for (String[] gone : new String[][] {{}, {RESUME}, {STOP_PAN}, {STOP_PAN, RESUME}}) {
            for (boolean arrow : new boolean[] {true, false}) {
                String what = String.join(" and ", gone) + (arrow ? "" : ", no arrow");
                vendor.free.add(PanTiltHal.UP);
                page.open();
                if (arrow) page.down(Way.UP);
                assertWithMessage(what).that(GeometryOwed.owed(GeometryOwed.prepare(1))).isEqualTo(arrow);
                sent();
                vendor.lost.addAll(List.of(gone));
                if (gone.length == 0) page.close();
                else assertThrows(IOException.class, page::close, what);
                List<String> all = new ArrayList<>(List.of(STOP_PAN, STOP_TILT, RESUME));
                if (arrow) all.add(LEAVE);
                assertWithMessage(what).that(sent()).containsExactlyElementsIn(all).inOrder();
                assertWithMessage(what).that(GeometryOwed.owed(GeometryOwed.prepare(1))).isFalse();
                vendor.lost.clear();
            }
        }
    }

    // ------------------------------------------------------------------ PanTiltShift, the page of the screen

    private final List<String> log = new ArrayList<>();
    private final PanTiltShift screen = new PanTiltShift(vendor.head, vendor.hal, PanTiltMove.Head.PANS, IN_A_GAME, log::add);

    private static final int IN_A_GAME = 7;

    @Test
    public void aGameAtTopSpeedHoldsThePictureAndTheHead() {
        assertThat(screen.refusal()).isEqualTo(0);
        vendor.speed = 2;
        vendor.plays = true;
        assertThat(screen.refusal()).isEqualTo(IN_A_GAME);
    }

    /** The head has no timeout of its own: each call that touches it sets the watchdog anew, also one that failed. */
    @Test
    public void theWatchdogFollowsEveryCallOfTheHead() throws Exception {
        List<Long> timers = new ArrayList<>();
        screen.timer(() -> timers.add(screen.motor().timer()));
        ShiftIo arrows = screen.shift();
        screen.open("test");
        arrows.press(Way.RIGHT, false);
        arrows.press(Way.RIGHT, true);
        arrows.release(Way.RIGHT);
        assertThat(timers).containsExactly(HeldMotor.WATCHDOG_MS, HeldMotor.WATCHDOG_MS, -1L).inOrder();
        arrows.press(Way.UP, false);
        vendor.lost.add(STOP_TILT);
        assertThrows(IOException.class, () -> arrows.release(Way.UP));
        assertThat(screen.close("test", false)).isFalse();
        assertThat(timers.subList(3, 6)).containsExactly(HeldMotor.WATCHDOG_MS, HeldMotor.RETRY_MS, HeldMotor.RETRY_MS).inOrder();
        assertThat(log).containsExactly("the head turns RIGHT", "the head turns UP", "test close: java.io.IOException: lost").inOrder();
        vendor.lost.clear();
        assertThat(screen.close("test", false)).isTrue();
        assertThat(timers.get(6)).isEqualTo(-1L);
    }

    /** The focus of the window goes with the arrow held: no key up comes any more, so both axes stop. */
    @Test
    public void aWindowThatLosesTheFocusStopsBothAxes() throws Exception {
        screen.open("test");
        screen.press(Way.RIGHT, false);
        sent();
        screen.release(null);
        assertThat(sent()).containsExactly(STOP_PAN, STOP_TILT).inOrder();
        assertThat(screen.motor().moving()).isFalse();
    }

    /** The keystone after a move cannot be paused: the page comes up all the same, and the log says so. A lost call never closes it. */
    @Test
    public void aPauseThatGotLostKeepsNoPageShut() {
        vendor.lost.add(PAUSE);
        assertThat(screen.open("test")).isTrue();
        assertThat(log).containsExactly("test open: java.io.IOException: lost");
        assertThat(screen.badReply(new IOException("lost"))).isFalse();
    }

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
