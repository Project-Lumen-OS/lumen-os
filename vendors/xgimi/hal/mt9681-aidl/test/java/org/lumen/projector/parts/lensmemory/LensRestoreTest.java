// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.lensmemory;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.parts.zoom.WalkingLens;
import org.lumen.projector.parts.zoom.ZoomHal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A stored position of the lens without the autofocus of the vendor's recall: Lumen moves the lens itself, in the stock's order, and only a
 * lens that is not at its place at the end is brought there by the vendor, whose autofocus the user then hears of.
 */
public final class LensRestoreTest {
    private static final int ID = 3, IRIS = 40, LIGHT = 5, CORNER = 20;
    private static final String VENDORS = "lensApply[3]", CHECK = "keystoneCheck", CORNERS = "keystoneApply";

    private final WalkingLens vendor = new WalkingLens();
    private final List<String> sent = vendor.sent;
    private final LensMemory.MemoryStore store = new LensMemory.MemoryStore();
    private final LensMemory memory = new LensMemory(vendor.memory, vendor.lens, vendor.page, store);

    @BeforeEach
    void aVendorAsItIs() {
        memory.clock(vendor);
        vendor.cornersMove = true;
        vendor.shiftedLimit = 3;
        vendor.pace = 45;                                              // 800 steps in a second, read five times
    }

    private static String optical(int step) { return "zoomOptical[" + step + "]"; }

    private static String digital(int step) { return "zoomDigital[" + step + "]"; }

    private static String limit(int step) { return "zoomLimit[" + step + "]"; }

    private static String aim(int axis, int hall) { return "shiftAim[" + axis + ", " + hall + "]"; }

    /** Saves the position with the option on. The recall of the vendor brings all of it, and focuses. */
    private void saved(int optical, int digital, int hallH, int hallV) throws Exception {
        vendor.iris = IRIS;
        vendor.light = LIGHT;
        vendor.corners.x[0] = CORNER;
        vendor.stands(optical, digital, hallH, hallV);
        memory.update(new LensMemory.Entry(ID, "Bed"));
        memory.noAutofocus(ID, true);
        vendor.during = () -> {
            vendor.iris = IRIS;
            vendor.light = LIGHT;
            vendor.corners.x[0] = CORNER;
            vendor.stands(optical, digital, hallH, hallV);
        };
        sent.clear();
        vendor.now = vendor.sleeps = 0;
    }

    private void isAt(String what, int optical, int digital, int hallH, int hallV) {
        assertWithMessage(what).that(vendor.optical).isEqualTo(optical);
        assertWithMessage(what).that(vendor.digital).isEqualTo(digital);
        assertWithMessage(what).that((double) vendor.hallH).isWithin(LensSnapshot.HALL_NEAR).of(hallH);
        assertWithMessage(what).that((double) vendor.hallV).isWithin(LensSnapshot.HALL_NEAR).of(hallV);
        assertWithMessage(what).that(vendor.iris).isEqualTo(IRIS);
        assertWithMessage(what).that(vendor.light).isEqualTo(LIGHT);
        assertWithMessage(what).that(vendor.corners.x[0]).isEqualTo(CORNER);
    }

    private long count(String call) { return sent.stream().filter(call::equals).count(); }

    // ------------------------------------------------------------------ the order
    @Test
    void theZoomGoesFirstThenTheShiftThenThePicture() throws Exception {
        saved(6, 1, -300, 1200);
        vendor.stands(2, 0, 900, -40);
        vendor.iris = 20;
        vendor.light = 8;
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(sent).containsExactly("zoomStart[]", optical(3), optical(4), optical(5), optical(6), digital(1), "zoomFinish[]", aim(ZoomHal.SHIFT_AIM_H, -300),
                aim(ZoomHal.SHIFT_AIM_V, 1200), "irisLevelSet[40]", "lightLevelSet[5]", CHECK, CORNERS).inOrder();
        isAt("", 6, 1, -300, 1200);
        assertWithMessage("it waited for the shift").that(vendor.sleeps).isGreaterThan(5);
        sent.clear();
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertWithMessage("where it stands already").that(sent).containsExactly("zoomStart[]", "zoomFinish[]").inOrder();
    }

    @Test
    void withoutTheOptionItIsTheVendorsRecallAlone() throws Exception {
        saved(6, 1, -300, 1200);
        memory.noAutofocus(ID, false);
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(sent).containsExactly(VENDORS);
    }

    /** Owners of a TITAN: the restore zoomed and then said that the projector had not done it. */
    @Test
    void fromEverywhereToEverywhereWithoutAWordAndWithoutAnAutofocus() throws Exception {
        int[][] stored = {{6, 0, -300, 1200}, {1, 0, 0, 0}, {10, 4, -300, 1200}}, from = {{2, 0, 0, 0}, {10, 3, 0, 0}, {9, 0, 900, -40}, {4, 0, 900, -40}, {6, 0, 900, -40}};
        for (int[] p : stored) {
            for (int[] s : from) {
                String way = Arrays.toString(s) + " to " + Arrays.toString(p);
                saved(p[0], p[1], p[2], p[3]);
                vendor.stands(s[0], s[1], s[2], s[3]);
                assertWithMessage(way).that(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
                isAt(way, p[0], p[1], p[2], p[3]);
                assertWithMessage(way).that(sent).doesNotContain(VENDORS);
                int open = 0;
                for (String c : sent) {
                    if (c.startsWith("zoomStart")) open++;
                    if (c.startsWith("zoomFinish")) open--;
                    if (c.startsWith("shiftAim")) assertWithMessage(way + ", the shift is not one of the zoom").that(open).isEqualTo(0);
                }
                assertWithMessage(way).that(open).isEqualTo(0);
            }
        }
    }

    // ------------------------------------------------------------------ the dial
    private LensSnapshot.Outcome to(int optical, int digital, int limit) throws Exception {
        sent.clear();
        vendor.now = 0;
        return new LensSnapshot(optical, digital, limit, 0, 0, LensSnapshot.NONE, LensSnapshot.NONE, null).restore(LensMemory.lens(vendor.lens, vendor.page), vendor);
    }

    private void inOrder(String... calls) { assertThat(sent).containsAtLeastElementsIn(calls).inOrder(); }

    /** What a dead process has left open is closed by the next one, so the zoom session is written down for as long as it is open. */
    @Test
    void theSessionOfTheZoomIsOwedWhileTheLensWalks() throws Exception {
        saved(6, 1, 0, 0);
        vendor.stands(2, 0, 0, 0);
        vendor.zoomStands = true;
        List<Boolean> owed = new ArrayList<>();
        memory.clock(new LensSnapshot.Clock() {
            @Override public long now() { return vendor.now; }

            @Override public void sleep(long ms) {
                owed.add(GeometryOwed.owed(GeometryOwed.ZOOM));
                vendor.zoomStands = false;
                vendor.optical = 3;
                vendor.sleep(ms);
            }
        });
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(owed).containsExactly(true);
        assertThat(GeometryOwed.owed(GeometryOwed.ZOOM)).isFalse();
    }

    /** The digital steps stand behind the last optical one, and the zone of the limit before the first. */
    @Test
    void theZoomWalksTheWholeDialAStepForACall() throws Exception {
        vendor.stands(10, 3, 0, 0);
        assertThat(to(0, 0, -2)).isEqualTo(LensSnapshot.Outcome.DONE);
        inOrder(digital(2), digital(1), digital(0), optical(9), optical(5), optical(0), limit(-1), limit(-2));
        assertThat(count(optical(5))).isEqualTo(1);
        assertThat(to(10, 4, 0)).isEqualTo(LensSnapshot.Outcome.DONE);
        inOrder(limit(-1), limit(0), optical(1), optical(10), digital(1), digital(4));
        assertWithMessage("a step that stands is not waited for").that(vendor.sleeps).isEqualTo(0);
    }

    @Test
    void aStepThatAShiftedLensRefusedIsSentAgainAfterTheShift() throws Exception {
        vendor.stands(5, 0, 900, 0);
        assertThat(to(1, 0, 0)).isEqualTo(LensSnapshot.Outcome.DONE);
        assertThat(count(optical(2))).isEqualTo(2);
        inOrder(optical(2), aim(ZoomHal.SHIFT_AIM_H, 0), optical(2), optical(1));
    }

    @Test
    void aZoomThatDoesNotMoveIsGivenUp() throws Exception {
        vendor.stands(1, 0, 0, 0);
        vendor.zoomStands = true;
        assertThat(to(4, 0, 0)).isEqualTo(LensSnapshot.Outcome.LENS_AWAY);
        assertWithMessage("once in each of the two tries").that(count(optical(2))).isEqualTo(2);
        assertThat(vendor.now).isEqualTo(2 * LensSnapshot.STEP_WAIT_MS);
        vendor.zoomStands = false;
        assertThat(to(12, 0, 0)).isEqualTo(LensSnapshot.Outcome.LENS_AWAY);
        assertWithMessage("a refusal is not waited for").that(vendor.now).isEqualTo(0);
    }

    /** The other two parts of the dial count as much as the lens: the picture has another size without them. */
    @Test
    void aPartOfTheDialThatIsRefusedIsNotArrived() throws Exception {
        vendor.stands(10, 3, 0, 0);
        vendor.refused.add(digital(2));
        assertThat(to(9, 0, 0)).isEqualTo(LensSnapshot.Outcome.LENS_AWAY);
        assertThat(vendor.now).isEqualTo(0);
        vendor.refused.clear();
        vendor.stands(0, 0, 0, 0);
        vendor.limit = -2;
        vendor.refused.add(limit(-1));
        assertThat(to(0, 0, 0)).isEqualTo(LensSnapshot.Outcome.LENS_AWAY);
        assertThat(vendor.now).isEqualTo(0);
        assertWithMessage("a copy without the zoom moves nothing").that(to(LensSnapshot.NONE, 0, 0)).isEqualTo(LensSnapshot.Outcome.LENS_AWAY);
        assertThat(sent).isEmpty();
    }

    /** A step that no lens has, out of a damaged store: the motor does not run for ever. */
    @Test
    void noWalkIsLongerThanTheLongestDial() throws Exception {
        vendor.opticalMax = 100_000;
        vendor.stands(0, 0, 0, 0);
        assertThat(to(LensSnapshot.MAX_STEPS, 0, 0)).isEqualTo(LensSnapshot.Outcome.DONE);
        vendor.stands(0, 0, 0, 0);
        assertThat(to(50_000, 0, 0)).isEqualTo(LensSnapshot.Outcome.LENS_AWAY);
        assertWithMessage("in two tries").that(vendor.optical).isEqualTo(2 * LensSnapshot.MAX_STEPS);
    }

    // ------------------------------------------------------------------ a position that Lumen did not save
    /** The vendor keeps it at 6, 1, -300, 1200, and Lumen has nothing of it: it is from the system of XGIMI, or from before Lumen's data went. */
    private void ofTheVendorAlone() throws Exception {
        saved(6, 1, -300, 1200);
        memory.noAutofocus(ID, false);
        store.put(LensMemory.SNAP + ID, null);
        vendor.stands(2, 0, 0, 0);
    }

    /** "The autofocus of the lens memory does not change with its setting." */
    @Test
    void theOptionCountsForItFromTheSecondMoveOn() throws Exception {
        ofTheVendorAlone();
        memory.noAutofocus(ID, true);
        assertWithMessage("the option is as the user set it").that(memory.noAutofocus(ID)).isTrue();
        assertWithMessage("nobody knows where it is").that(memory.kept(ID)).isFalse();
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.WITH_AUTOFOCUS);
        assertThat(sent).containsExactly(VENDORS);
        isAt("the vendor brought it", 6, 1, -300, 1200);
        sent.clear();
        vendor.stands(2, 0, 900, -40);
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(sent).doesNotContain(VENDORS);
        isAt("and Lumen without an autofocus", 6, 1, -300, 1200);
        memory.noAutofocus(ID, false);
        sent.clear();
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertWithMessage("off is off at once").that(sent).containsExactly(VENDORS);
    }

    @Test
    void itCountsAtOnceWhenTheLensStandsThere() throws Exception {
        ofTheVendorAlone();
        vendor.stands(6, 1, -300, 1200);
        for (String elsewhere : new String[] {"{\"curID\":2,\"isAtPosition\":true}", "{\"curID\":3,\"isAtPosition\":false}", null}) {
            vendor.status = elsewhere;
            memory.noAutofocus(ID, true);
            assertWithMessage(elsewhere).that(memory.kept(ID)).isFalse();
        }
        vendor.status = "{\"curID\":3,\"isAtPosition\":true}";
        memory.noAutofocus(ID, true);
        assertWithMessage("only reads").that(sent).isEmpty();
        vendor.stands(2, 0, 900, -40);
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(sent).doesNotContain(VENDORS);
        isAt("", 6, 1, -300, 1200);
    }

    /** Without the shift the picture would come back in part, so the vendor brings it until the shift can be read. */
    @Test
    void aCopyWithoutTheShiftIsNone() throws Exception {
        saved(6, 1, -300, 1200);
        vendor.noHalls = true;
        memory.update(new LensMemory.Entry(ID, "Bed"));
        assertThat(memory.kept(ID)).isFalse();
        assertThat(memory.copyText(ID)).startsWith("s1;6;1;0;-;-;");
        for (String copy : new String[] {memory.copyText(ID), "s0;of another version"}) {
            store.put(LensMemory.SNAP + ID, copy);
            vendor.stands(2, 0, 0, 0);
            sent.clear();
            assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.WITH_AUTOFOCUS);
            assertThat(sent).containsExactly(VENDORS);
            assertWithMessage("a read in part is none").that(memory.copyText(ID)).isEqualTo(copy);
        }
        vendor.noHalls = false;
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.WITH_AUTOFOCUS);
        assertThat(memory.kept(ID)).isTrue();
    }

    // ------------------------------------------------------------------ what cannot be finished
    @Test
    void aLensThatDoesNotArriveIsBroughtByTheVendorOnce() throws Exception {
        saved(6, 1, -300, 1200);
        vendor.stands(6, 1, 900, -40);
        vendor.refused.add(aim(ZoomHal.SHIFT_AIM_H, -300));
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.WITH_AUTOFOCUS);
        assertWithMessage("a refused aim is not waited for").that(vendor.sleeps).isEqualTo(0);
        assertThat(count(VENDORS)).isEqualTo(1);
        assertWithMessage("the rest is the vendor's too").that(sent).doesNotContain("irisLevelSet[40]");
        isAt("", 6, 1, -300, 1200);
        vendor.stands(6, 1, 900, -40);
        vendor.refused.add(VENDORS);
        vendor.during = null;
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.REFUSED);
        assertThat(LensMemory.moving()).isFalse();
    }

    /** One that stands still has stopped. One that is on its way gets half a minute, as from the vendor. */
    @Test
    void aSlowLensIsWaitedForAndOneThatStoppedIsNot() throws Exception {
        saved(6, 1, -300, 1200);
        vendor.stands(6, 1, 900, -40);
        vendor.pace = 0;
        vendor.shortBy = 200;
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.WITH_AUTOFOCUS);
        assertThat(vendor.now).isEqualTo(LensSnapshot.STILL_MS);
        vendor.shortBy = 0;
        vendor.pace = 6;
        vendor.now = 0;
        vendor.stands(6, 1, -300, 900);
        sent.clear();
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(vendor.now).isGreaterThan(2 * LensSnapshot.STILL_MS);
        assertThat(sent).doesNotContain(VENDORS);
        vendor.now = 0;
        vendor.stands(6, 1, -300, -5000);
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.WITH_AUTOFOCUS);
        assertThat(vendor.now).isEqualTo(LensSnapshot.WAIT_MS);
    }

    /** The motor starts a second after its call, and its readings shake by a few units also when it stands. */
    @Test
    void aLateStartIsNoStopAndAShakingReadingIsNoMove() throws Exception {
        saved(6, 1, -300, 1200);
        vendor.stands(6, 1, 900, -40);
        vendor.late = 5;
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(sent).doesNotContain(VENDORS);
        vendor.stands(6, 1, 900, -40);
        vendor.pace = 0;
        vendor.shortBy = 200;
        vendor.jitter = LensSnapshot.HALL_STILL;
        vendor.now = 0;
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.WITH_AUTOFOCUS);
        assertThat(vendor.now).isEqualTo(LensSnapshot.STILL_MS);
    }

    /** The vendor's own readings are no better than this, so an axis so near to its place is there, and is not sent again. */
    @Test
    void nearEnoughIsThere() throws Exception {
        saved(6, 1, -300, 1200);
        vendor.pace = 0;
        vendor.shortBy = LensSnapshot.HALL_NEAR;
        vendor.stands(6, 1, 900, -40);
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(vendor.now).isEqualTo(0);
        sent.clear();
        vendor.stands(6, 1, -300 + LensSnapshot.HALL_NEAR, 1200 - LensSnapshot.HALL_NEAR);
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(sent).containsExactly("zoomStart[]", "zoomFinish[]").inOrder();
    }

    /** The lowest and the highest level of the light are levels. Anything else in the store is none and changes nothing. */
    @Test
    void everyLevelOfTheLightComesBackAndNoOther() throws Exception {
        for (int level = 0; level <= 11; level++) {
            vendor.light = 5;
            sent.clear();
            LensSnapshot s = new LensSnapshot(vendor.optical, vendor.digital, vendor.limit, 0, 0, LensSnapshot.NONE, level, null);
            assertThat(s.restore(LensMemory.lens(vendor.lens, vendor.page), vendor)).isEqualTo(LensSnapshot.Outcome.DONE);
            assertWithMessage("" + level).that(vendor.light).isEqualTo(level < 1 || level > 10 ? 5 : level);
        }
    }

    @Test
    void cornersThatAreNotTakenDoNotMoveTheLensAgain() throws Exception {
        saved(6, 1, -300, 1200);
        vendor.stands(2, 0, 0, 0);
        vendor.cornersStand = true;
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.REFUSED);
        assertThat(vendor.optical).isEqualTo(6);
        assertThat(sent).doesNotContain(VENDORS);
        vendor.cornersStand = false;
        vendor.refused.add(CHECK);
        sent.clear();
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.REFUSED);
        assertWithMessage("corners that the vendor's check refuses").that(sent).doesNotContain(CORNERS);
        vendor.refused.clear();
        vendor.lost.add(CHECK);
        assertWithMessage("a check without an answer").that(memory.recall(ID)).isEqualTo(LensMemory.Recall.REFUSED);
    }

    /** The four corners mean nothing in the vendor's other kinds of keystone: they are not written there, and the user hears that the picture is another. */
    @Test
    void cornersAreNotForAnotherKindOfKeystone() throws Exception {
        saved(6, 1, -300, 1200);
        vendor.warped = true;
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.REFUSED);
        assertThat(sent).doesNotContain(CORNERS);
        vendor.warped = false;
        vendor.corners.x[0] = CORNER + 100;
        vendor.warpsNext = true;
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.REFUSED);
        assertThat(sent).contains(CORNERS);
    }

    @Test
    void theOtherCornersOfTheGridStayAsTheyAre() throws Exception {
        saved(6, 1, -300, 1200);
        vendor.corners.x[0] = CORNER + 100;
        vendor.corners.x[40] = 1920;
        vendor.corners.y[40] = 1080;
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(vendor.corners.x[0]).isEqualTo(CORNER);
        assertThat(vendor.corners.x[40]).isEqualTo(1920);
        assertThat(vendor.corners.y[40]).isEqualTo(1080);
    }

    /** The clock of the app, which every other test here replaces. */
    @Test
    void theRealClockWaits() throws Exception {
        long before = System.nanoTime(), now = LensSnapshot.REAL.now();
        LensSnapshot.REAL.sleep(3);
        assertThat(System.nanoTime() - before).isAtLeast(3_000_000L);
        long waited = LensSnapshot.REAL.now() - now;
        assertWithMessage("a clock that no change of the date moves").that(waited).isAtLeast(2L);
        assertWithMessage("in milliseconds").that(waited).isLessThan(60_000L);
    }

    @Test
    void aSecondMoveDuringTheWaitIsBusy() throws Exception {
        saved(6, 1, -300, 1200);
        vendor.stands(6, 1, 0, 0);
        List<Object> meanwhile = new ArrayList<>();
        memory.clock(new LensSnapshot.Clock() {
            @Override public long now() { return vendor.now; }

            @Override public void sleep(long ms) {
                vendor.sleep(ms);
                try {
                    meanwhile.add(memory.recall(ID));
                } catch (Exception e) {
                    meanwhile.add(e);
                }
            }
        });
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(meanwhile).isNotEmpty();
        for (Object m : meanwhile) assertThat(m).isEqualTo(LensMemory.Recall.BUSY);
        assertThat(sent).doesNotContain(VENDORS);
    }
}
