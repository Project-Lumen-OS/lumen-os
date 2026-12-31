// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.LensList;
import org.lumen.menu.ResultKind;

/** The stored positions of the lens: the list as each firmware writes it, the names, the six places, and one move at a time. */
public final class LensMemoryTest {
    private static final String SAVE = "lensCreate[", OPTION = LensMemory.NO_AF, COPY = LensMemory.SNAP;

    private final WalkingLens vendor = new WalkingLens();
    private final Kept store = new Kept();
    private final LensMemory memory = new LensMemory(vendor.memory, null, store);
    private final List<String> sent = vendor.sent;

    private static String entry(Object id, String name) { return "{\"id\":" + id + ",\"name\":\"" + name + "\"}"; }

    private static String list(String... entries) { return "{\"count\":" + entries.length + ",\"memories\":[" + String.join(",", entries) + "]}"; }

    // ------------------------------------------------------------------ what the vendor writes
    /** 1.2.64 writes numbers, 1.3.38 writes texts. */
    @Test
    void bothFirmwaresHaveTheirList() throws Exception {
        for (String text : new String[] {list(entry(1, "Sofa"), entry(3, "Bed")), "{\"count\":\"2\",\"memories\":[" + entry("\"1\"", "Sofa") + "," + entry("\"3\"", "Bed") + "]}"}) {
            vendor.list = text;
            assertThat(memory.list().toString()).isEqualTo("[1:Sofa, 3:Bed]");
        }
        for (String none : new String[] {"", null, "{\"count\":0}", "{\"count\":\"0\",\"memories\":[]}"}) {
            vendor.list = none;
            assertWithMessage(none).that(memory.list()).isEmpty();
        }
        vendor.list = list(entry(0, "zero"), entry(1000, "far"), "{\"name\":\"nobody\"}", "5", entry("\"x\"", "text"), entry("\"\"", "empty"), "{\"id\":2}");
        assertWithMessage("what could not be sent back").that(memory.list().toString()).isEqualTo("[2:]");
    }

    /** Else the next position would get the number of one that is there, and the vendor keeps both. */
    @Test
    void anAnswerThatIsNoListIsNotAnEmptyOne() {
        for (String broken : new String[] {"{", "[1]", "not json", "{\"count\":2}", "{\"error\":1}"}) {
            vendor.list = broken;
            assertThrows(IllegalStateException.class, memory::list);
            assertThrows(IllegalStateException.class, () -> memory.create("Sofa"));
            assertWithMessage(broken).that(new LensRecall(memory, () -> false).lensList()).isNull();
        }
        assertThat(sent).isEmpty();
    }

    /** 1.3.38 writes its yes as a raw byte. */
    @Test
    void whereTheLensStands() throws Exception {
        String at = "{\"curID\":3,\"isAtPosition\":";
        String[] yes = {at + "\u0001}", at + "true}"};
        String[] no = {at + "\u0000}", at + "false}", "{\"curID\":-1,\"isAtPosition\":\u0000}", "{\"curID\":\"x\",\"isAtPosition\":true}", "garbage", "", null};
        for (String s : yes) {
            vendor.status = s;
            assertWithMessage(s).that(memory.current()).isEqualTo(3);
        }
        for (String s : no) {
            vendor.status = s;
            assertWithMessage(s).that(memory.current()).isEqualTo(-1);
        }
    }

    // ------------------------------------------------------------------ names and places
    @Test
    void aNewPositionGetsTheNextNumber() throws Exception {
        vendor.list = list(entry(1, "Sofa"), entry(3, "Bed"));
        assertThat(memory.create(" Wall ")).isEqualTo(LensMemory.Save.DONE);
        assertThat(sent).containsExactly(SAVE + "4, {\"id\":4,\"name\":\"Wall\"}]");
        sent.clear();
        assertThat(memory.create("   ")).isEqualTo(LensMemory.Save.EMPTY_NAME);
        assertThat(memory.create(" Sofa ")).isEqualTo(LensMemory.Save.TAKEN_NAME);
        assertThat(sent).isEmpty();
        vendor.refused.add(SAVE + "4, {\"id\":4,\"name\":\"Desk\"}]");
        assertThat(memory.create("Desk")).isEqualTo(LensMemory.Save.REFUSED);
    }

    /** Old firmwares write a name into their list as it is, so a quote in it would break the list of all. */
    @Test
    void aNameIsShortAndCannotBreakTheList() throws Exception {
        assertThat(LensMemory.clean(" a\nb\u0007\"\\c ")).isEqualTo("abc");
        assertThat(LensMemory.clean(" Sofa, left side ")).isEqualTo("Sofa, left side");
        assertThat(LensMemory.clean("abcdefghijklmnopqrstuvwxyz0123456789")).hasLength(LensMemoryHal.NAME_MAX);
        assertThat(LensMemory.clean(null)).isEmpty();
        assertThat(LensMemory.json(1, "a\"b\\c", null)).isEqualTo("{\"id\":1,\"name\":\"a\\\"b\\\\c\"}");
        assertThat(LensMemory.json(LensMemoryHal.ID_MAX, "é".repeat(LensMemoryHal.NAME_MAX), LensMemory.UPDATE_ALL).length()).isAtMost(LensMemoryHal.JSON_MAX);
    }

    @Test
    void sixPositionsAreAll() throws Exception {
        String[] all = new String[LensMemoryHal.SLOTS];
        for (int i = 0; i < all.length; i++) all[i] = entry(i + 1, "P" + i);
        vendor.list = list(all);
        assertThat(memory.create("Seventh")).isEqualTo(LensMemory.Save.FULL);
        vendor.list = list(java.util.Arrays.copyOf(all, all.length - 1));
        assertThat(memory.create("Sixth")).isEqualTo(LensMemory.Save.DONE);
        vendor.list = list(entry(LensMemoryHal.ID_MAX - 1, "Last but one"));
        assertThat(memory.create("Last")).isEqualTo(LensMemory.Save.DONE);
        vendor.list = list(entry(LensMemoryHal.ID_MAX, "Last"));
        assertThat(memory.create("No number left")).isEqualTo(LensMemory.Save.FULL);
    }

    /** What an old mistake left on projectors: six saves under one number. Each can be seen and deleted. */
    @Test
    void sixSavesUnderOneNumberCanBeDeletedOneByOne() throws Exception {
        vendor.list = list(Collections.nCopies(6, entry("\"1\"", "Position 1")).toArray(new String[0]));
        assertThat(memory.list()).hasSize(6);
        assertThat(memory.delete(memory.list().get(5))).isTrue();
        assertThat(sent).containsExactly("lensDelete[1]");
    }

    @Test
    void aRenameAndANewSaveOfAPosition() throws Exception {
        vendor.list = list(entry(1, "Sofa"), entry(3, "Bed"));
        LensMemory.Entry sofa = memory.list().get(0);
        assertThat(memory.rename(sofa, "Bed")).isEqualTo(LensMemory.Save.TAKEN_NAME);
        assertThat(memory.rename(sofa, " ")).isEqualTo(LensMemory.Save.EMPTY_NAME);
        assertThat(sent).isEmpty();
        assertThat(memory.rename(sofa, "Sofa")).isEqualTo(LensMemory.Save.DONE);
        assertThat(memory.update(sofa)).isTrue();
        assertThat(sent).containsExactly("lensUpdate[1, {\"id\":1,\"name\":\"Sofa\",\"option\":\"rename_only\"}]", "lensUpdate[1, {\"id\":1,\"name\":\"Sofa\",\"option\":\"update_all\"}]").inOrder();
    }

    // ------------------------------------------------------------------ one move at a time
    private static final String GO = "lensApply[3]";

    /** Whoever moves it: the page, or the network API. */
    @Test
    void aSecondMoveWaitsForTheFirst() throws Exception {
        LensRecall network = new LensRecall(new LensMemory(new WalkingLens().memory, null, new Kept()), () -> false);
        List<Object> meanwhile = new ArrayList<>();
        vendor.list = list(entry(1, "Sofa"));
        vendor.during = () -> {
            meanwhile.add(LensMemory.moving());
            meanwhile.add(memory.recall(1));
            meanwhile.add(network.lensRecall(1).reason);
            meanwhile.add(new LensRecall(memory, () -> false).lensList().moving);
        };
        assertThat(memory.recall(3)).isEqualTo(LensMemory.Recall.DONE);
        assertThat(meanwhile).containsExactly(true, LensMemory.Recall.BUSY, ProjectorFeatures.LensPositions.MOVING, true).inOrder();
        assertThat(sent).containsExactly(GO);
        assertThat(LensMemory.moving()).isFalse();
        vendor.during = () -> { throw new IllegalStateException("the vendor died"); };
        assertThrows(IllegalStateException.class, () -> memory.recall(3));
        vendor.during = null;
        vendor.refused.add(GO);
        assertThat(memory.recall(3)).isEqualTo(LensMemory.Recall.REFUSED);
        vendor.refused.clear();
        assertWithMessage("a move that failed holds nothing").that(memory.recall(3)).isEqualTo(LensMemory.Recall.DONE);
    }

    /** The position has an iris of its own, and who keeps the one of the user hears of it only when the lens is there. */
    @Test
    void whoAsksForItHearsOfEveryArrival() throws Exception {
        List<String> came = new ArrayList<>();
        assertThat(copies.arrives(iris -> came.add(iris + " " + LensMemory.moving()))).isSameInstanceAs(copies);
        assertThat(copies.recall(3)).isEqualTo(LensMemory.Recall.DONE);
        assertWithMessage("before anybody else moves the lens, and Lumen has no copy of it").that(came).containsExactly("null true");
        store.put(COPY + 3, "s1;3;0;0;0;0;55;7;-");
        assertThat(copies.recall(3)).isEqualTo(LensMemory.Recall.DONE);
        store.put(COPY + 3, "s1;3;0;0;0;0;-;7;-");
        assertThat(copies.recall(3)).isEqualTo(LensMemory.Recall.DONE);
        copies.noAutofocus(3, true);
        store.put(COPY + 3, null);
        assertThat(copies.recall(3)).isEqualTo(LensMemory.Recall.WITH_AUTOFOCUS);
        assertThat(came).containsExactly("null true", "55 true", "null true", "null true").inOrder();
        store.put(COPY + 3, null);
        vendor.refused.add(GO);
        assertThat(copies.recall(3)).isEqualTo(LensMemory.Recall.REFUSED);
        assertThat(came).hasSize(4);
    }

    @Test
    void theNetworkSeesTheListAndMovesTheLens() {
        LensRecall network = new LensRecall(memory, () -> false);
        vendor.list = list(entry(1, "Sofa"), entry(3, "Bed"));
        vendor.status = "{\"curID\":3,\"isAtPosition\":\u0001}";
        LensList l = network.lensList();
        assertThat(l.toString()).isEqualTo("[1:Sofa, 3:Bed] at 3");
        assertThat(l.moving).isFalse();
        assertThat(network.lensBusy()).isNull();
        assertThat(network.lensRecall(3).kind).isEqualTo(ResultKind.DONE);
        assertThat(sent).containsExactly(GO);
        vendor.refused.add(GO);
        assertThat(network.lensRecall(3).kind).isEqualTo(ResultKind.FAILED);
        vendor.during = () -> { throw new IllegalStateException("the vendor died"); };
        assertThat(network.lensRecall(3).kind).isEqualTo(ResultKind.FAILED);
    }

    /** Also when it comes up while our own motor stops, which can take seconds. */
    @Test
    void underTheEyeProtectionTheNetworkMovesNothing() {
        boolean[] covered = {true};
        LensRecall network = new LensRecall(memory, () -> covered[0]);
        assertThat(network.lensRecall(3).reason).isEqualTo(ProjectorFeatures.LensPositions.EYE_PROTECTION);
        covered[0] = false;
        vendor.stops = () -> covered[0] = true;
        assertThat(network.lensRecall(3).reason).isEqualTo(ProjectorFeatures.LensPositions.EYE_PROTECTION);
        assertThat(sent).isEmpty();
        assertThat(LensMemory.moving()).isFalse();
    }

    // ------------------------------------------------------------------ Lumen's own copy of a position
    private final LensMemory copies = new LensMemory(vendor.memory, vendor.lens, store);

    @Test
    void aCopyComesWithASaveAndGoesWithThePosition() throws Exception {
        vendor.list = list(entry(3, "Bed"));
        assertThat(copies.noAutofocus(3)).isFalse();
        assertWithMessage("the option is for a lens that Lumen moves").that(List.of(copies.hasOwnWay(), memory.hasOwnWay())).containsExactly(true, false).inOrder();
        assertThat(copies.create("Wall")).isEqualTo(LensMemory.Save.DONE);
        assertThat(copies.kept(4)).isTrue();
        copies.noAutofocus(4, true);
        assertThat(copies.noAutofocus(4)).isTrue();
        copies.noAutofocus(4, false);
        assertThat(store.get(OPTION + 4)).isNull();
        vendor.optical = 9;
        LensMemory.Entry bed = new LensMemory.Entry(3, "Bed");
        assertThat(copies.update(bed)).isTrue();
        assertThat(LensSnapshot.decode(store.get(COPY + 3)).optical).isEqualTo(9);
        String copy = store.get(COPY + 3);
        vendor.optical = 2;
        copies.rename(bed, "Bedroom");
        assertThat(store.get(COPY + 3)).isEqualTo(copy);
        copies.noAutofocus(3, true);
        vendor.refused.add("lensUpdate[3, {\"id\":3,\"name\":\"Bed\",\"option\":\"update_all\"}]");
        assertThat(copies.update(bed)).isFalse();
        assertWithMessage("the vendor still has the old place, and so does the copy").that(store.get(COPY + 3)).isEqualTo(copy);
        vendor.refused.add("lensDelete[3]");
        assertThat(copies.delete(bed)).isFalse();
        assertThat(copies.noAutofocus(3)).isTrue();
        vendor.refused.clear();
        assertThat(copies.delete(bed)).isTrue();
        assertThat(store.get(COPY + 3)).isNull();
        assertThat(store.get(OPTION + 3)).isNull();
    }

    @Test
    void aSaveThatTheVendorRefusedLeavesNoCopy() throws Exception {
        vendor.list = list();
        vendor.refused.add(SAVE + "1, {\"id\":1,\"name\":\"Desk\"}]");
        assertThat(copies.create("Desk")).isEqualTo(LensMemory.Save.REFUSED);
        assertThat(store.get(COPY + 1)).isNull();
    }

    /** Each value is read on its own: one that the unit does not answer is left out, and without the zoom and the shift there is no copy at all. */
    @Test
    void whatCannotBeReadIsNotInTheCopy() throws Exception {
        LensMemory.Entry bed = new LensMemory.Entry(3, "Bed");
        vendor.optical = 9;
        vendor.lost.addAll(List.of("zoomLimitStep", "irisLevel", "lightLevel", "corners"));
        copies.update(bed);
        assertThat(store.get(COPY + 3)).isEqualTo("s1;9;0;-;0;0;-;-;-");
        assertThat(copies.kept(3)).isTrue();
        vendor.lost.add("zoomStep");
        copies.update(bed);
        assertThat(store.get(COPY + 3)).isEqualTo("s1;-;-;-;0;0;-;-;-");
        assertWithMessage("a lens that is only half known").that(copies.kept(3)).isFalse();
        vendor.lost.add("shiftHalls");
        copies.update(bed);
        assertThat(store.get(COPY + 3)).isNull();
    }

    @Test
    void aCopyIsReadBackAsItWasWritten() {
        LensSnapshot all = new LensSnapshot(12, 3, -1, -120, 2400, 55, 6, new int[] {1, 2, 3, 4, 5, 6, 7, 8});
        LensSnapshot some = new LensSnapshot(4, LensSnapshot.NONE, LensSnapshot.NONE, 0, 0, LensSnapshot.NONE, 7, null);
        assertThat(all.encode()).isEqualTo("s1;12;3;-1;-120;2400;55;6;1,2,3,4,5,6,7,8");
        assertThat(some.encode()).isEqualTo("s1;4;-;-;0;0;-;7;-");
        LensSnapshot ends = new LensSnapshot(0, 0, 0, -5000, 5000, 20, 1, null), others = new LensSnapshot(0, 0, 0, 5000, -5000, 20, 1, null),
                noShift = new LensSnapshot(4, 0, 0, LensSnapshot.NONE, LensSnapshot.NONE, 20, 1, null);
        for (LensSnapshot s : new LensSnapshot[] {all, some, ends, others, noShift}) assertThat(LensSnapshot.decode(s.encode()).encode()).isEqualTo(s.encode());
        for (String other : new String[] {null, "", "s2;1;2;3;4;5;6;7;-", "s1;1;2;3;4;5;6;7;-;10;20", "s2;1;2;3;4;5;6;7;-;101;0", "s2;1;2;3;4;5;6;7;-;0;-101", "s2;1;2;3;4;5;6;7;-;x;0", "s1;1;2;3", "s1;x;2;3;4;5;6;7;-", "s1;1;2;3;4;5;6;7;1,2", "s1;1;2;3;9999;5;6;7;-", "s1;1;2;3;-9999;5;6;7;-",
                "s1;1;2;3;4;9999;6;7;-", "s1;1;2;3;4;-9999;6;7;-"}) {
            assertWithMessage(other).that(LensSnapshot.decode(other)).isNull();
        }
    }

    @Test
    void aCopyByTheSharesIsReadBackAsItWasWritten() {
        LensSnapshot first = new LensSnapshot(12, 3, 0, LensSnapshot.NONE, LensSnapshot.NONE, 55, 6, null, -43, 100), then = new LensSnapshot(12, 3, 0, -462, 1772, 55, 6, null, -100, 0);
        assertThat(first.encode()).isEqualTo("s2;12;3;0;-;-;55;6;-;-43;100");
        assertThat(then.encode()).isEqualTo("s2;12;3;0;-462;1772;55;6;-;-100;0");
        for (LensSnapshot s : new LensSnapshot[] {first, then}) {
            assertThat(LensSnapshot.decode(s.encode()).encode()).isEqualTo(s.encode());
            assertThat(s.whole()).isTrue();
        }
        assertThat(new LensSnapshot(LensSnapshot.NONE, 0, 0, 1, 1, 55, 6, null, 1, 1).whole()).isFalse();
    }

    @Test
    void theSharesAreReadOutOfTheTwoAnswersOfTheVendor() {
        assertThat(LensSnapshot.shares("0.43,0.00", "0.00,0.37")).isEqualTo(new int[] {-43, 37});
        assertThat(LensSnapshot.shares("0.00,0.00", "1.00,0.00")).isEqualTo(new int[] {0, -100});
        assertThat(LensSnapshot.shares(" -0.08,0.00 ", "0.00,1.02")).isEqualTo(new int[] {-8, 100});
        for (String none : new String[] {null, "", "\ufffd\ufffd", "0.43", "0.43,0.00,1", "37,0"}) {
            assertWithMessage(none).that(LensSnapshot.shares(none, "0.00,0.00")).isNull();
            assertWithMessage(none).that(LensSnapshot.shares("0.00,0.00", none)).isNull();
        }
    }

    @Test
    void theHallsAreReadOutOfTheVendorsSentence() {
        assertThat(LensSnapshot.halls("Hor hall -120, step 3480; ver hall 2400, step 3250")).isEqualTo(new int[] {-120, 2400});
        assertThat(LensSnapshot.halls("Hor hall -5000, step 0; ver hall 5000, step 9")).isEqualTo(new int[] {-5000, 5000});
        assertThat(LensSnapshot.halls("Hor hall 5000, step 0; ver hall -5000, step 9")).isEqualTo(new int[] {5000, -5000});
        for (String none : new String[] {null, "", "no Tilt-Shift", "Hor hall 5001, step 1; ver hall 0, step 1", "Hor hall 0, step 1; ver hall -5001, step 1"}) {
            assertWithMessage(none).that(LensSnapshot.halls(none)).isNull();
        }
    }
}
