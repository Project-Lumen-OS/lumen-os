// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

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
    private static final String VENDORS = "lensApply[3]", CORNERS = "cornersBack[" + CORNER + ", 0, 0, 0, 0, 0, 0, 0]";

    private final WalkingLens vendor = new WalkingLens();
    private final List<String> sent = vendor.sent;
    private final Kept store = new Kept();
    private final LensMemory memory = new LensMemory(vendor.memory, vendor.lens, store);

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

    private static String aim(LensSnapshot.Axis axis, int hall) { return "shiftAim[" + axis + ", " + hall + "]"; }

    /** Saves the position with the option on. The recall of the vendor brings all of it, and focuses. */
    private void saved(int optical, int digital, int hallH, int hallV) throws Exception {
        vendor.iris = IRIS;
        vendor.light = LIGHT;
        vendor.corners[0] = CORNER;
        vendor.stands(optical, digital, hallH, hallV);
        memory.update(new LensMemory.Entry(ID, "Bed"));
        memory.noAutofocus(ID, true);
        vendor.during = () -> {
            vendor.iris = IRIS;
            vendor.light = LIGHT;
            vendor.corners[0] = CORNER;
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
        assertWithMessage(what).that(vendor.corners[0]).isEqualTo(CORNER);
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
        assertThat(sent).containsExactly("zoomStart[]", optical(3), optical(4), optical(5), optical(6), digital(1), "zoomFinish[]", aim(LensSnapshot.Axis.H, -300),
                aim(LensSnapshot.Axis.V, 1200), "irisLevelSet[40]", "lightLevelSet[5]", CORNERS).inOrder();
        isAt("", 6, 1, -300, 1200);
        assertWithMessage("it waited for the shift").that(vendor.sleeps).isGreaterThan(5);
        sent.clear();
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertWithMessage("where it stands already").that(sent).containsExactly("zoomStart[]", "zoomFinish[]", CORNERS).inOrder();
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

    /** The keystone is no longer in the mode of the four corners: the zoom, the shift, the iris and the light have come all the same. */
    @Test
    void whoAsksForItHearsOfAPositionThatCameWithoutItsCorners() throws Exception {
        List<Integer> irises = new ArrayList<>();
        memory.arrives(irises::add);
        saved(6, 1, -300, 1200);
        vendor.stands(2, 0, 900, -40);
        vendor.iris = 20;
        vendor.refused.add(CORNERS);
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.REFUSED);
        assertThat(vendor.iris).isEqualTo(IRIS);
        assertThat(irises).containsExactly(IRIS);
        vendor.refused.clear();
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(irises).containsExactly(IRIS, IRIS);
        vendor.stands(2, 0, 900, -40);
        vendor.zoomStands = true;
        vendor.refused.add(VENDORS);
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.REFUSED);
        assertWithMessage("the lens is not there").that(irises).hasSize(2);
        vendor.refused.clear();
        vendor.stands(2, 0, 900, -40);
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.WITH_AUTOFOCUS);
        assertWithMessage("the vendor brought it, once").that(irises).containsExactly(IRIS, IRIS, IRIS);
    }

    // ------------------------------------------------------------------ the dial
    private LensSnapshot.Outcome to(int optical, int digital, int limit) throws Exception {
        sent.clear();
        vendor.now = 0;
        return new LensSnapshot(optical, digital, limit, 0, 0, LensSnapshot.NONE, LensSnapshot.NONE, null).restore(vendor.lens, vendor, () -> true);
    }

    private void inOrder(String... calls) { assertThat(sent).containsAtLeastElementsIn(calls).inOrder(); }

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
        inOrder(optical(2), aim(LensSnapshot.Axis.H, 0), optical(2), optical(1));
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

    // ------------------------------------------------------------------ a firmware that does not say the halls
    /** The motor of the vendor stops so many halls before its aim. */
    private static final int SHORT = 10;

    /**
     * Units as they were read: the ends of a TITAN Noir Max and of a Dangbei S9 in halls from the middle, and the hall of that middle on each axis. The third one is made up:
     * its middles are those of a T10, the farthest from hall 0 of all that were read, and so its sides are short and long.
     */
    private void unit(int kind) {
        vendor.noHalls = true;
        vendor.pace = 0;
        vendor.shortBy = SHORT;
        vendor.ends = new int[][] {{1068, 1208, 1579, 1772}, {1632, 1603, 1475, 1711}, {1690, 772, 1520, 900}}[kind];
        vendor.middleH = new int[] {0, -15, 456}[kind];
        vendor.middleV = new int[] {0, -160, 289}[kind];
    }

    private long aims() { return sent.stream().filter(c -> c.startsWith("shiftAim")).count(); }

    private long aims(LensSnapshot.Axis axis) { return sent.stream().filter(c -> c.startsWith("shiftAim[" + axis)).count(); }

    /** A lens at these shares, as near as halls can say it. */
    private void standsAt(int shareH, int shareV) {
        int[] e = vendor.ends;
        vendor.stands(6, 1, vendor.middleH + shareH * (shareH < 0 ? e[0] : e[1]) / 100, vendor.middleV + shareV * (shareV < 0 ? e[2] : e[3]) / 100);
    }

    /**
     * "The restore without autofocus always focuses": the service of these firmwares answers two broken characters in place of the halls. From the middle and from both
     * ends to every seventh place and to those next to the middle and the ends, which are the hard ones.
     */
    @Test
    void whereTheHallsCannotBeReadTheSharesBringTheLensThere() throws Exception {
        List<Integer> places = new ArrayList<>(List.of(-99, -98, -97, -96, -5, -3, -2, -1, 1, 2, 3, 5, 96, 97, 98, 99));
        for (int p = -100; p <= 100; p += 7) places.add(p);
        int beside = 0;
        for (int kind = 0; kind < 3; kind++) {
            unit(kind);
            for (int place : places) for (int from : new int[] {0, -100, 100}) {
                String way = "unit " + kind + " from " + from + " to " + place;
                standsAt(place, -place);
                int h = vendor.hallH, v = vendor.hallV;
                saved(6, 1, h, v);
                standsAt(from, from);
                assertWithMessage(way).that(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
                assertWithMessage(way).that(sent).doesNotContain(VENDORS);
                assertWithMessage(way).that(Math.max(aims(LensSnapshot.Axis.H), aims(LensSnapshot.Axis.V))).isAtMost(LensSnapshot.SHARE_ROUNDS);
                isAt(way, 6, 1, h, v);
                boolean exact = memory.copyText(ID).endsWith(";" + String.join(";", shares()));
                sent.clear();
                standsAt(from, from);
                assertWithMessage(way).that(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
                if (exact) assertWithMessage(way + ": the second time it knows the halls").that(Math.max(aims(LensSnapshot.Axis.H), aims(LensSnapshot.Axis.V))).isAtMost(1);
                else beside++;
                isAt(way, 6, 1, h, v);
            }
        }
        assertWithMessage("these are the hard places, and still not one in ten ends a hundredth beside it").that(10 * beside).isLessThan(3 * 3 * places.size());
    }

    /** What the vendor says of the lens where it stands. */
    private List<String> shares() throws Exception {
        int[] now = vendor.lens.shiftShares();
        return List.of("" + now[0], "" + now[1]);
    }

    @Test
    void aPositionOfTheVendorAloneIsLearnedByItsSharesToo() throws Exception {
        unit(0);
        ofTheVendorAlone();
        memory.noAutofocus(ID, true);
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.WITH_AUTOFOCUS);
        assertThat(memory.kept(ID)).isTrue();
        assertThat(memory.copyText(ID)).startsWith("s2;6;1;0;-;-;");
        assertThat(memory.copyText(ID)).endsWith(";-28;68");
        vendor.stands(2, 0, 900, -40);
        sent.clear();
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(sent).doesNotContain(VENDORS);
        isAt("", 6, 1, -300, 1200);
    }

    /** An axis that is there is left alone, and a lens that does not follow gets no more than its aims and then the vendor. */
    @Test
    void bySharesTooTheVendorBringsWhatDoesNotArrive() throws Exception {
        unit(1);
        saved(6, 1, -300, 1200);
        vendor.stands(6, 1, -300, 0);
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(aims(LensSnapshot.Axis.H)).isEqualTo(0);
        vendor.shortBy = 3_000;
        vendor.stands(6, 1, -300, 300);
        sent.clear();
        vendor.now = 0;
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.WITH_AUTOFOCUS);
        assertThat(aims()).isEqualTo(LensSnapshot.SHARE_ROUNDS);
        assertThat(vendor.now).isEqualTo(LensSnapshot.SHARE_ROUNDS * LensSnapshot.SHARE_STILL_MS);
        assertThat(count(VENDORS)).isEqualTo(1);
        vendor.shortBy = SHORT;
        vendor.stands(6, 1, -300, -900);
        vendor.ends = null;                                             // and it falls silent
        sent.clear();
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.WITH_AUTOFOCUS);
        assertThat(aims()).isEqualTo(0);
    }

    private static LensSnapshot at(int hallH, int hallV, int shareH, int shareV) { return new LensSnapshot(6, 1, 0, hallH, hallV, LensSnapshot.NONE, LensSnapshot.NONE, null, shareH, shareV); }

    @Test
    void aRefusedAimAndANoOfTheEyesEndTheRestoreByTheShares() throws Exception {
        LensSnapshot there = at(LensSnapshot.NONE, LensSnapshot.NONE, 20, 30);
        unit(0);
        vendor.stands(6, 1, 0, 0);
        vendor.refused.add(aim(LensSnapshot.Axis.H, 20 * ShareAxis.HALLS + SHORT));
        assertThat(there.restore(vendor.lens, vendor, () -> true)).isEqualTo(LensSnapshot.Outcome.LENS_AWAY);
        assertThat(aims()).isEqualTo(1);
        vendor.refused.clear();
        sent.clear();
        assertThat(there.restore(vendor.lens, vendor, () -> !sent.contains("zoomFinish[]"))).isEqualTo(LensSnapshot.Outcome.LENS_AWAY);
        assertThat(aims()).isEqualTo(0);
        assertThat(there.learned()).isNull();
    }

    /** A lens that does not follow the corrections: a hundredth beside its place is there, and two are not. */
    @Test
    void aHundredthBesideItIsThereAndTwoAreNot() throws Exception {
        unit(0);
        vendor.ends = new int[] {1000, 1000, 1000, 1000};
        vendor.shortBy = 3_000;
        for (LensSnapshot there : new LensSnapshot[] {at(300, 0, 30, 0), at(0, 300, 0, 30)}) {
            boolean h = there.shareH != 0;
            vendor.stands(6, 1, h ? 290 : 0, h ? 0 : 290);
            assertThat(there.restore(vendor.lens, vendor, () -> true)).isEqualTo(LensSnapshot.Outcome.DONE);
            assertWithMessage("it has not moved").that(h ? vendor.hallH : vendor.hallV).isEqualTo(290);
            vendor.stands(6, 1, h ? 280 : 0, h ? 0 : 280);
            assertThat(there.restore(vendor.lens, vendor, () -> true)).isEqualTo(LensSnapshot.Outcome.LENS_AWAY);
        }
    }

    /** A unit whose sides are the other way round than on those that were read: the vendor has it soon, and the lens is not driven on to its end. */
    @Test
    void aLensThatGoesTheOtherWayGetsNoMoreAims() throws Exception {
        unit(0);
        vendor.turned = true;
        for (int[] c : new int[][] {{-40, 1}, {40, 1}, {-20, 2}, {20, 2}, {4, 2}}) {
            vendor.stands(6, 1, 0, 0);
            sent.clear();
            assertThat(at(LensSnapshot.NONE, LensSnapshot.NONE, c[0], 0).restore(vendor.lens, vendor, () -> true)).isEqualTo(LensSnapshot.Outcome.LENS_AWAY);
            assertWithMessage("" + c[0]).that(aims()).isEqualTo(c[1]);
        }
    }

    /** What it keeps of a restore are the halls that came there: of the axis that went, and nothing when they were known. */
    @Test
    void onlyNewHallsAreKept() throws Exception {
        unit(0);
        vendor.ends = new int[] {1300, 1300, 1300, 1300};
        int none = LensSnapshot.NONE;
        for (int[] c : new int[][] {{20, 0, 260, none}, {0, 20, none, 260}}) {
            vendor.stands(6, 1, 0, 0);
            LensSnapshot first = at(none, none, c[0], c[1]);
            assertThat(first.restore(vendor.lens, vendor, () -> true)).isEqualTo(LensSnapshot.Outcome.DONE);
            assertThat(first.learned().encode()).isEqualTo(at(c[2], c[3], c[0], c[1]).encode());
            for (int from : new int[] {0, 1300}) {
                vendor.stands(6, 1, c[0] == 0 ? 0 : from, c[1] == 0 ? 0 : from);
                LensSnapshot again = LensSnapshot.decode(first.learned().encode());
                assertThat(again.restore(vendor.lens, vendor, () -> true)).isEqualTo(LensSnapshot.Outcome.DONE);
                assertWithMessage("from below and from above to the same hall").that(vendor.hallH + vendor.hallV).isEqualTo(260);
                assertThat(again.learned()).isNull();
            }
        }
    }

    /** One rest for each aim and no longer, and half a minute for a lens that is still on its way. */
    @Test
    void theWaitByTheSharesEndsWithTheLens() throws Exception {
        unit(0);
        vendor.ends = new int[] {1300, 1300, 1300, 1300};
        vendor.stands(6, 1, 0, 0);
        assertThat(at(LensSnapshot.NONE, LensSnapshot.NONE, 20, 30).restore(vendor.lens, vendor, () -> true)).isEqualTo(LensSnapshot.Outcome.DONE);
        assertThat(vendor.now).isEqualTo(LensSnapshot.SHARE_STILL_MS);
        vendor.pace = 5;
        vendor.now = 0;
        vendor.stands(6, 1, 1300, 0);
        assertThat(at(LensSnapshot.NONE, LensSnapshot.NONE, -100, 0).restore(vendor.lens, vendor, () -> true)).isEqualTo(LensSnapshot.Outcome.LENS_AWAY);
        assertThat(vendor.now).isEqualTo(LensSnapshot.WAIT_MS);
    }

    // ------------------------------------------------------------------ what cannot be finished
    @Test
    void aLensThatDoesNotArriveIsBroughtByTheVendorOnce() throws Exception {
        saved(6, 1, -300, 1200);
        vendor.stands(6, 1, 900, -40);
        vendor.refused.add(aim(LensSnapshot.Axis.H, -300));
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
        assertThat(sent).containsExactly("zoomStart[]", "zoomFinish[]", CORNERS).inOrder();
    }

    /** The lowest and the highest level of the light are levels. Anything else in the store is none and changes nothing. */
    @Test
    void everyLevelOfTheLightComesBackAndNoOther() throws Exception {
        for (int level = 0; level <= 11; level++) {
            vendor.light = 5;
            sent.clear();
            LensSnapshot s = new LensSnapshot(vendor.optical, vendor.digital, vendor.limit, 0, 0, LensSnapshot.NONE, level, null);
            assertThat(s.restore(vendor.lens, vendor, () -> true)).isEqualTo(LensSnapshot.Outcome.DONE);
            assertWithMessage("" + level).that(vendor.light).isEqualTo(level < 1 || level > 10 ? 5 : level);
        }
    }

    @Test
    void cornersThatAreNotTakenDoNotMoveTheLensAgain() throws Exception {
        saved(6, 1, -300, 1200);
        vendor.stands(2, 0, 0, 0);
        vendor.refused.add(CORNERS);
        assertThat(memory.recall(ID)).isEqualTo(LensMemory.Recall.REFUSED);
        assertThat(vendor.optical).isEqualTo(6);
        assertThat(sent).doesNotContain(VENDORS);
        vendor.refused.clear();
        vendor.lost.add("cornersBack");
        assertWithMessage("a call without an answer").that(memory.recall(ID)).isEqualTo(LensMemory.Recall.REFUSED);
        assertThat(sent).doesNotContain(VENDORS);
    }

    /** Somebody comes near the lens after any of the calls: what runs ends, the zoom is closed, and nothing else goes out, not the vendor's way either. */
    @Test
    void theEyeProtectionIsAskedBeforeEachThingThatGoesOut() throws Exception {
        for (int[] s : new int[][] {{2, 0, 900, -40}, {10, 3, 900, -40}}) {
            for (int n = 0, all = 1; n <= all; n++) {
                saved(6, 1, -300, 1200);
                vendor.stands(s[0], s[1], s[2], s[3]);
                vendor.iris = 20;
                vendor.light = 8;
                int calls = n;
                LensMemory.Recall r = memory.recall(ID, () -> sent.size() < calls);
                List<String> late = new ArrayList<>(sent.subList(Math.min(calls, sent.size()), sent.size()));
                late.remove("zoomFinish[]");
                late.removeIf(c -> c.startsWith("lightLevelSet"));                 // one question for the iris and the light
                assertWithMessage("after " + n).that(late).isEmpty();
                assertWithMessage("after " + n).that(sent).doesNotContain(VENDORS);
                if (n == all) assertThat(r).isEqualTo(LensMemory.Recall.DONE);
                else assertWithMessage("after " + n).that(r).isEqualTo(LensMemory.Recall.REFUSED);
                if (n == 0) {
                    saved(6, 1, -300, 1200);
                    vendor.stands(s[0], s[1], s[2], s[3]);
                    vendor.iris = 20;
                    vendor.light = 8;
                    memory.recall(ID);
                    all = sent.size();
                }
            }
        }
    }

    /** A lens that did not get there, and one that did while the rest had to stay as it was, are two answers. */
    @Test
    void whatTheEyeProtectionLeftUndoneIsSaid() throws Exception {
        sent.clear();
        assertThat(new LensSnapshot(vendor.optical + 1, 0, 0, 0, 0, 40, 5, null).restore(vendor.lens, vendor, () -> false)).isEqualTo(LensSnapshot.Outcome.LENS_AWAY);
        assertThat(sent).isEmpty();
        int[] asked = {0};
        assertThat(new LensSnapshot(vendor.optical, 0, 0, 0, 0, 40, 5, null).restore(vendor.lens, vendor, () -> asked[0]++ == 0)).isEqualTo(LensSnapshot.Outcome.PICTURE_AWAY);
        assertThat(sent).containsExactly("zoomStart[]", "zoomFinish[]").inOrder();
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
