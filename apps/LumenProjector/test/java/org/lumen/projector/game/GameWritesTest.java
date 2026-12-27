// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.projector.panel.StockSteps;

/** What the vendors of the three families with a game menu are sent for a speed and for each item, when, and when not. */
public final class GameWritesTest {
    private final GameVendor.Lane lane = new GameVendor.Lane();
    private final GameVendor vendor = new GameVendor(lane);
    private final List<Integer> ends = new ArrayList<>();

    private GameWrites on(GameSteps steps) { return new GameWrites(lane, steps, GameVendor::styles); }

    private void speed(GameWrites w, int to) { w.speed(now -> to, 1, (h, back) -> ends.add(back)); }

    /** The menu is open on HDMI 1 (everything has been read), then {@code i} is set to {@code value}. */
    private void item(GameWrites w, GameItem i, int value) {
        w.read(vendor, 1);
        vendor.calls();
        w.item(i, value, 1, (h, back) -> ends.add(back));
        lane.run(5_000);
    }

    /** The store of the app for the picks and the user's own values. */
    private static final class Mem implements GameHdr.Store, GamePicture.Store {
        final Map<String, Integer> v = new HashMap<>();
        int pick = GameHdr.NONE;

        @Override public int load() { return pick; }
        @Override public void save(int mode) { pick = mode; }
        @Override public int get(String key) { return v.getOrDefault(key, GamePicture.NONE); }
        @Override public void put(String key, int value) { if (value == GamePicture.NONE) v.remove(key); else v.put(key, value); }
        @Override public Set<String> keys() { return new HashSet<>(v.keySet()); }
    }

    @AfterEach
    void noStore() {
        GameHdr.install(null);
        GamePicture.installOwn(null);
    }

    // ================================================================== the speed

    @Test
    void theZ9xSwitchesTheGameOnAgainAndResetsTheKeystoneOnceTheSpeedIsRead() {
        vendor.speedTakes = 4_300;
        speed(on(StockSteps.hidl()), GameState.TOP_HFR);
        lane.run(4_000);
        assertThat(vendor.writes()).containsExactly("speed=2", "game=on").inOrder();
        assertThat(ends).isEmpty();
        lane.run(1_000);
        assertThat(vendor.writes()).containsExactly("keystone reset");
        assertThat(ends).containsExactly(GameState.TOP_HFR);
        lane.run(5_000);
        assertThat(vendor.calls()).isEmpty();
    }

    @Test
    void theZ9xDoesNotStartAGameThatDoesNotRun() {
        vendor.runs = false;
        speed(on(StockSteps.hidl()), GameState.BASIC);
        lane.run(5_000);
        assertThat(vendor.writes()).containsExactly("speed=0");
        vendor.yes = false;
        vendor.runs = true;
        speed(on(StockSteps.hidl()), GameState.BASIC_HFR);
        lane.run(5_000);
        assertWithMessage("the vendor said no to the speed").that(vendor.writes()).containsExactly("speed=1");
        assertThat(ends).containsExactly(GameState.BASIC, GameState.BASIC_HFR).inOrder();
    }

    @Test
    void theHbSendsVrrAndTheStyleAgainAfterEverySpeedAndThenTheKeystone() {
        vendor.has.put("vrr", 1);
        vendor.has.put("pic", 3);
        speed(on(StockSteps.aidl()), GameState.TOP_HFR);
        lane.run(0);
        assertThat(vendor.writes()).containsExactly("speed=2");
        assertThat(ends).containsExactly(GameState.TOP_HFR);
        lane.run(199);
        assertThat(vendor.calls()).isEmpty();
        lane.run(1);
        assertThat(vendor.writes()).containsExactly("vrr=1", "pic=3", "contrast=0", "keystone reset").inOrder();
    }

    @Test
    void aGameModeThatDoesNotAnswerIsNotStartedAndStopsNoSpeed() {
        vendor.silent.add("game");
        speed(on(StockSteps.hidl()), GameState.TOP);
        lane.run(5_000);
        assertThat(vendor.writes()).containsExactly("speed=3", "keystone reset").inOrder();
        speed(on(StockSteps.aidl()), GameState.TOP_HFR);
        lane.run(5_000);
        assertThat(vendor.writes()).containsExactly("speed=2", "keystone reset").inOrder();
        assertThat(ends).containsExactly(GameState.TOP, GameState.TOP_HFR).inOrder();
    }

    /** The row Game speed of the HB is there with the game mode off too: a style would change the picture of a film. */
    @Test
    void withoutAGameOnlyTheKeystoneFollows() {
        vendor.runs = false;
        speed(on(StockSteps.aidl()), GameState.TOP_HFR);
        lane.run(5_000);
        assertThat(vendor.writes()).containsExactly("speed=2", "keystone reset").inOrder();
    }

    @Test
    void theHbLeavesTopSpeedWithoutVrr() {
        vendor.has.put("vrr", 1);
        speed(on(StockSteps.aidl()), GameState.BASIC_HFR);
        lane.run(5_000);
        assertThat(vendor.writes()).containsExactly("vrr=0", "speed=1", "vrr=0", "pic=0", "contrast=0").inOrder();
        vendor.silent.add("vrr");
        speed(on(StockSteps.aidl()), GameState.BASIC);
        lane.run(5_000);
        assertWithMessage("a VRR that does not answer holds nothing up").that(vendor.writes()).containsExactly("speed=0", "pic=0", "contrast=0").inOrder();
        speed(on(StockSteps.aidl("GAME_VRR", "GAME_PICTURE")), GameState.BASIC_HFR);
        lane.run(5_000);
        assertWithMessage("a unit without VRR and styles").that(vendor.writes()).containsExactly("speed=1");
    }

    @Test
    void theX50ResetsTheKeystoneBeforeTopSpeed() {
        vendor.has.put("contrast", 0);
        speed(on(Mt9681GameSteps.steps()), GameState.TOP);
        lane.run(5_000);
        assertThat(vendor.writes()).containsExactly("keystone reset", "speed=3", "vrr=0", "pic=0", "contrast=0").inOrder();
        assertThat(ends).containsExactly(GameState.TOP);
    }

    @Test
    void theX50SendsOnlyWhatChanges() {
        GameWrites w = on(Mt9681GameSteps.steps());
        vendor.has.put("speed", GameState.TOP);
        speed(w, GameState.TOP);
        lane.run(5_000);
        assertThat(vendor.writes()).isEmpty();
        speed(w, GameState.TOP_HFR);
        lane.run(5_000);
        assertWithMessage("the high frame rate alone").that(vendor.writes()).containsExactly("speed=2");
        vendor.has.put("speed", 9);
        speed(w, GameState.BASIC);
        lane.run(5_000);
        assertThat(vendor.writes()).isEmpty();
        assertThat(ends).containsExactly(GameState.TOP, GameState.TOP_HFR, GameWrites.NONE).inOrder();
    }

    @Test
    void aModelWithoutTheKeystoneCallGetsTheSpeedAlone() {
        vendor.silent.add("keystone");
        for (GameSteps s : List.of(StockSteps.hidl(), StockSteps.aidl(), Mt9681GameSteps.steps())) {
            vendor.has.put("speed", GameState.BASIC);
            speed(on(s), GameState.TOP);
            lane.run(5_000);
            assertThat(vendor.writes()).contains("speed=3");
        }
        assertThat(ends).containsExactly(GameState.TOP, GameState.TOP, GameState.TOP);
    }

    @Test
    void aSpeedThatTheVendorNeverTakesEndsAfterSixSecondsWithoutTheRest() {
        vendor.deaf.add("speed");
        for (GameSteps s : List.of(StockSteps.hidl(), StockSteps.aidl())) {
            speed(on(s), GameState.TOP);
            lane.run(5_900);
            assertThat(ends).isEmpty();
            lane.run(100);
            assertThat(ends).containsExactly(GameState.BASIC);
            lane.run(5_000);
            assertThat(vendor.writes()).doesNotContain("keystone reset");
            ends.clear();
        }
    }

    /** A sleep until the vendor agreed held the light and the keystone for up to 6 s: they wait in the same queue. */
    @Test
    void theHalThreadIsFreeWhileTheVendorAppliesTheSpeed() {
        vendor.speedTakes = 4_300;
        for (GameSteps s : List.of(StockSteps.hidl(), StockSteps.aidl(), Mt9681GameSteps.steps())) {
            vendor.has.put("speed", GameState.BASIC);
            speed(on(s), GameState.TOP);
            lane.run(1_000);
            long asked = lane.now;
            long[] light = {-1};
            lane.post("light off", 0, h -> light[0] = lane.now, () -> { });
            lane.run(10);
            assertThat(light[0]).isEqualTo(asked);
            assertThat(ends).isEmpty();
            lane.run(6_000);
            assertThat(ends).containsExactly(GameState.TOP);
            ends.clear();
        }
    }

    @Test
    void nothingIsSentForAnInputThatIsNotOnTheWindow() {
        GameWrites w = on(StockSteps.hidl());
        vendor.has.put("source", 2);
        speed(w, GameState.TOP);
        vendor.has.put("source", 2);
        w.speed(now -> GameState.TOP, 3, (h, back) -> ends.add(back));
        lane.run(5_000);
        assertThat(vendor.writes()).isEmpty();
        assertThat(ends).containsExactly(GameWrites.NONE, GameWrites.NO_HDMI).inOrder();
        ends.clear();
        vendor.has.put("source", 0);
        w.speed(now -> GameState.TOP, GameWrites.WINDOW, (h, back) -> ends.add(back));
        lane.run(5_000);
        assertThat(vendor.writes()).isEmpty();
        assertThat(ends).containsExactly(GameWrites.NO_HDMI);
        vendor.has.put("source", 2);
        w.speed(now -> GameState.TOP, GameWrites.WINDOW, (h, back) -> ends.add(back));
        lane.run(5_000);
        assertThat(ends).containsExactly(GameWrites.NO_HDMI, GameState.TOP).inOrder();
    }

    @Test
    void aWriteEndsWhenTheHalGoesAway() {
        List<GameHal> hal = new ArrayList<>();
        vendor.speedTakes = 4_300;
        on(StockSteps.hidl()).speed(now -> GameState.TOP, 1, (h, back) -> { hal.add(h); ends.add(back); });
        lane.run(1_000);
        lane.away = true;
        lane.run(1_000);
        assertThat(ends).containsExactly(GameWrites.NONE);
        assertThat(hal).containsExactly((Object) null);
    }

    // ================================================================== the items

    @Test
    void anItemIsWrittenOnlyAfterItsGetterAnswered() {
        for (GameItem i : EnumSet.complementOf(EnumSet.of(GameItem.SPEED))) {
            on(Mt9681GameSteps.steps()).item(i, i == GameItem.SOUND ? 191 : 1, 1, (h, back) -> ends.add(back));
            lane.run(5_000);
            assertWithMessage("%s", i).that(vendor.writes()).isEmpty();
        }
        assertThat(new HashSet<>(ends)).containsExactly(GameWrites.NONE);
        GameWrites z9x = on(StockSteps.hidl());
        z9x.item(GameItem.SUPER_RESOLUTION, 1, 1, (h, back) -> {});
        lane.run(5_000);
        assertWithMessage("proven on the Z9X long ago").that(vendor.writes()).containsExactly("sr=1");
    }

    @Test
    void everyItemOfTheX50HasItsCall() {
        vendor.has.put("pic", 2);
        Object[][] rows = {{GameItem.VRR, 1, "vrr=1"}, {GameItem.DARK, 1, "dark of 2=1"}, {GameItem.SUPER_RESOLUTION, 1, "sr=1"},
                {GameItem.SOUND, 194, "snd=194"}, {GameItem.COLOR_SPACE, 7, "cs=7"}, {GameItem.FREE_SYNC, 1, "fs=1"}, {GameItem.ASPECT, 5, "ar=5"}};
        vendor.has.put("cs", 4);
        for (Object[] r : rows) {
            item(on(Mt9681GameSteps.steps()), (GameItem) r[0], (Integer) r[1]);
            assertWithMessage("%s", r[0]).that(vendor.writes()).containsExactly(r[2]);
            assertWithMessage("%s", r[0]).that(ends.remove(0)).isEqualTo(r[1]);
        }
        item(on(Mt9681GameSteps.steps()), GameItem.PICTURE, 4);
        assertWithMessage("the style, then the user's contrast over its own").that(vendor.writes()).containsExactly("pic=4", "contrast=0").inOrder();
        assertThat(vendor.has.get("contrast in the picture")).isEqualTo(0);
    }

    /** Their vendor puts the contrast of the style on as that of the MT9681 projectors does. */
    @Test
    void theGmpfProjectorsKeepTheContrastOfTheUserToo() {
        for (GameSteps s : List.of(StockSteps.hidl(), StockSteps.aidl())) {
            vendor.has.put("contrast", 0);
            item(on(s), GameItem.PICTURE, 1);
            assertThat(vendor.writes()).containsExactly("pic=1", "contrast=0").inOrder();
            assertThat(vendor.has.get("contrast in the picture")).isEqualTo(0);
        }
    }

    @Test
    void aGmpfProjectorIsNotSentWhatItsStockDoesNotHave() {
        vendor.has.put("snd", 190);
        for (Object[] r : new Object[][] {{GameItem.SOUND, 193}, {GameItem.ASPECT, 5}, {GameItem.HDR, 1}, {GameItem.COLOR_SPACE, 4}, {GameItem.FREE_SYNC, 1}, {GameItem.PICTURE, 5}, {GameItem.VRR, 2}}) {
            item(on(StockSteps.hidl()), (GameItem) r[0], (Integer) r[1]);
            assertWithMessage("%s", r[0]).that(vendor.writes()).isEmpty();
        }
        for (GameItem i : new GameItem[] {GameItem.SOUND, GameItem.SUPER_RESOLUTION}) {
            item(on(StockSteps.aidl()), i, i == GameItem.SOUND ? 191 : 1);
            assertWithMessage("the HB has no %s", i).that(vendor.writes()).isEmpty();
        }
    }

    @Test
    void anItemThatTheVendorDoesNotTakeIsClosedUntilTheNextBoot() {
        GameWrites w = on(Mt9681GameSteps.steps());
        vendor.deaf.add("vrr");
        long began = lane.now;
        List<Long> at = new ArrayList<>();
        w.read(vendor, 1);
        w.item(GameItem.VRR, 1, 1, (h, back) -> { ends.add(back); at.add(lane.now - began); });
        lane.run(5_000);
        assertThat(ends).containsExactly(0);
        assertThat(at.get(0)).isAtLeast(1_500L);
        assertThat(at.get(0)).isLessThan(1_800L);
        vendor.deaf.clear();
        assertThat(w.read(vendor, 1).closed).containsExactly(GameItem.VRR);
        vendor.calls();
        item(w, GameItem.VRR, 1);
        assertWithMessage("an answer in between opens it no more").that(vendor.writes()).isEmpty();
        item(on(Mt9681GameSteps.steps()), GameItem.VRR, 1);
        assertThat(vendor.writes()).containsExactly("vrr=1");
        GameWrites z9x = on(StockSteps.hidl());
        vendor.deaf.add("ar");
        item(z9x, GameItem.ASPECT, 1);
        vendor.calls();
        item(z9x, GameItem.ASPECT, 2);
        assertWithMessage("a proven one may be tried again").that(vendor.writes()).containsExactly("ar=2");
    }

    /** Only an answer that disagrees closes an item: a vendor that says nothing for a while has refused nothing. */
    @Test
    void aReadBackThatDoesNotComeClosesNothing() {
        GameWrites w = on(Mt9681GameSteps.steps());
        w.read(vendor, 1);
        vendor.silent.add("vrr");
        w.item(GameItem.VRR, 1, 1, (h, back) -> ends.add(back));
        lane.run(5_000);
        assertThat(ends).containsExactly(GameWrites.NONE);
        assertThat(w.read(vendor, 1).closed).isEmpty();
        vendor.silent.clear();
        vendor.calls();
        item(w, GameItem.VRR, 0);
        assertThat(vendor.writes()).containsExactly("vrr=0");
    }

    @Test
    void aSlowAnswerCounts() {
        GameWrites w = on(StockSteps.aidl());
        w.read(vendor, 1);
        vendor.deaf.add("vrr");
        w.item(GameItem.VRR, 1, 1, (h, back) -> ends.add(back));
        lane.run(700);
        vendor.has.put("vrr", 1);
        lane.run(150);
        assertThat(ends).containsExactly(1);
        assertThat(w.took(GameItem.VRR, 1, ends.get(0))).isTrue();
        assertThat(w.took(GameItem.VRR, 1, 0)).isFalse();
        assertThat(w.took(GameItem.SPEED, GameState.TOP, GameState.TOP)).isTrue();
        assertThat(w.took(GameItem.SPEED, GameState.TOP, GameState.BASIC)).isFalse();
    }

    /** A family with something of its own behind the two calls of the stock. */
    @Test
    void whatBelongsToTheHdrItemFollowsItsCalls() {
        int[] all = {GameHdr.OFF, GameHdr.MAPPING, GameHdr.HGIG};
        item(on(new GameSteps(2).item(GameItem.HDR, all, all).afterHdr(h -> vendor.calls.add("the rest"))), GameItem.HDR, GameHdr.HGIG);
        assertThat(vendor.writes()).containsExactly("mapping=0", "hgig=1", "the rest").inOrder();
    }

    /** Both ends of a slider are places of it. */
    @Test
    void aValueOfASliderIsFrom0To100() {
        for (int v : new int[] {0, 100}) assertThat(PictureValues.valid(v)).isTrue();
        for (int v : new int[] {-1, 101}) assertThat(PictureValues.valid(v)).isFalse();
    }

    @Test
    void anItemHasItsKeyInTheMenu() {
        assertThat(GameItem.of("vrr")).isEqualTo(GameItem.VRR);
        assertThat(GameItem.of("none")).isNull();
        assertThat(new GameSteps(3).ports()).isEqualTo(3);
        assertThat(on(StockSteps.aidl()).gate(GameItem.SOUND)).isEqualTo(GameWrites.Gate.UNKNOWN);
    }

    @Test
    void theHdrItemTakesOnlyHdr10AndKeepsThePickOfAGame() {
        Mem mem = new Mem();
        GameHdr.install(mem);
        GameWrites w = on(Mt9681GameSteps.steps());
        item(w, GameItem.HDR, GameHdr.HGIG);
        assertThat(vendor.writes()).containsExactly("mapping=0", "hgig=1").inOrder();
        assertThat(mem.pick).isEqualTo(GameHdr.HGIG);
        vendor.runs = false;
        item(w, GameItem.HDR, GameHdr.MAPPING);
        assertThat(vendor.writes()).containsExactly("mapping=1", "hgig=0").inOrder();
        assertWithMessage("outside a game nothing is a pick").that(mem.pick).isEqualTo(GameHdr.HGIG);
        vendor.runs = true;
        for (int signal : new int[] {0, 2, 4, 5, 6}) {
            vendor.has.put("hdr", signal);
            item(w, GameItem.HDR, GameHdr.OFF);
            assertThat(vendor.writes()).isEmpty();
        }
    }

    // ================================================================== reads

    @Test
    void aReadKeepsWhatIsNoAnswerOut() {
        vendor.has.putAll(Map.of("vrr", -1, "pic", -1, "snd", 0, "cs", 5, "ar", 3, "sr", 2, "mapping", 7));
        vendor.silent.add("fs");
        GameRead r = on(Mt9681GameSteps.steps()).read(vendor, 1);
        assertThat(r.value(GameItem.VRR)).isEqualTo(0);
        assertThat(r.raw(GameItem.PICTURE)).isEqualTo(-1);
        assertThat(r.value(GameItem.PICTURE)).isEqualTo(0);
        assertThat(r.value(GameItem.SOUND)).isEqualTo(190);
        for (GameItem i : new GameItem[] {GameItem.COLOR_SPACE, GameItem.ASPECT, GameItem.SUPER_RESOLUTION, GameItem.HDR, GameItem.FREE_SYNC}) {
            assertWithMessage("%s", i).that(r.raw(i)).isNull();
        }
        assertThat(new int[] {r.width, r.height, r.rateCenti}).isEqualTo(new int[] {3840, 2160, 11988});
        assertWithMessage("not read on this family").that(r.allm).isNull();
        vendor.has.put("pic", 9);
        vendor.calls();
        assertThat(on(StockSteps.hidl()).read(vendor, 1).raw(GameItem.DARK)).isNull();
        assertWithMessage("dark scenes belong to a style").that(vendor.calls()).doesNotContain("dark of 9?");
        vendor.signal = null;
        assertThat(on(StockSteps.hidl()).read(vendor, 1).rateCenti).isEqualTo(0);
        assertThat(on(StockSteps.hidl()).read(vendor, 1).allm).isFalse();
    }

    @Test
    void aReadHasTheAnswersOfTheVendor() {
        vendor.has.putAll(Map.of("speed", 2, "vrr", 1, "pic", 2, "dark of 2", 1, "fs", 1, "hdr", 5, "allm", 1));
        vendor.runs = false;
        GameRead r = on(Mt9681GameSteps.steps()).read(vendor, 1);
        assertThat(r.raw(GameItem.SPEED)).isEqualTo(2);
        assertThat(r.running).isFalse();
        assertThat(r.value(GameItem.VRR)).isEqualTo(1);
        assertThat(r.value(GameItem.DARK)).isEqualTo(1);
        assertThat(r.value(GameItem.FREE_SYNC)).isEqualTo(1);
        assertThat(r.hdr).isEqualTo(5);
        assertThat(on(StockSteps.hidl()).read(vendor, 1).allm).isTrue();
        vendor.has.putAll(Map.of("speed", 9, "dark of 2", 0));
        vendor.silent.add("hdr");
        r = on(Mt9681GameSteps.steps()).read(vendor, 1);
        assertWithMessage("no speed of the four").that(r.raw(GameItem.SPEED)).isNull();
        assertThat(r.value(GameItem.DARK)).isEqualTo(0);
        assertThat(r.hdr).isEqualTo(-1);
        vendor.silent.add("speed");
        assertThat(on(Mt9681GameSteps.steps()).read(vendor, 1).raw(GameItem.SPEED)).isNull();
    }

    @Test
    void withoutAPortOnlyTheProjectorIsRead() {
        GameRead r = on(StockSteps.hidl()).read(vendor, 0);
        assertThat(r.running).isTrue();
        assertThat(vendor.calls()).containsExactly("speed?", "game?", "signal?", "hdr?").inOrder();
    }

    @Test
    void theFrameCounterAsksThePanelWhileVrrRuns() {
        vendor.has.put("output rate", 97);
        assertThat(on(Mt9681GameSteps.steps()).fps(vendor, 1)).isEqualTo(120);
        vendor.has.put("vrr", 1);
        assertThat(on(Mt9681GameSteps.steps()).fps(vendor, 1)).isEqualTo(97);
        assertThat(on(StockSteps.aidl()).fps(vendor, 1)).isEqualTo(97);
        assertWithMessage("the Z9X has no such call").that(on(StockSteps.hidl()).fps(vendor, 1)).isEqualTo(120);
        for (int[] rate : new int[][] {{0, -1}, {1, 1}, {500, 500}, {501, -1}}) {
            vendor.has.put("output rate", rate[0]);
            assertThat(on(Mt9681GameSteps.steps()).fps(vendor, 1)).isEqualTo(rate[1]);
        }
        vendor.signal = null;
        assertThat(on(StockSteps.hidl()).fps(vendor, 1)).isEqualTo(-1);
    }

    // ================================================================== sent again

    private String reassert(GameWrites w, int port) {
        List<String> line = new ArrayList<>();
        w.reassert(port, line::add);
        lane.run(5_000);
        assertThat(line).hasSize(1);
        return line.get(0);
    }

    @Test
    void theVendorsOwnStartGetsVrrTheStyleAndTheContrastAgain() {
        vendor.has.putAll(Map.of("vrr", 1, "pic", 2, "contrast", 0, "contrast in the picture", 1));
        assertThat(reassert(on(Mt9681GameSteps.steps()), 1)).startsWith("sent vrr pic");
        assertThat(vendor.writes()).containsExactly("vrr=1", "pic=2", "contrast=0").inOrder();
        assertThat(vendor.has.get("contrast in the picture")).isEqualTo(0);
        vendor.has.put("pic", 9);
        assertThat(reassert(on(Mt9681GameSteps.steps()), 1)).startsWith("sent vrr |");
        assertThat(vendor.writes()).containsExactly("vrr=1", "contrast=0").inOrder();
        vendor.runs = false;
        assertThat(reassert(on(Mt9681GameSteps.steps()), 1)).startsWith("game mode off");
        vendor.runs = true;
        assertThat(reassert(on(Mt9681GameSteps.steps()), 2)).startsWith("nothing sent");
        lane.away = true;
        assertThat(reassert(on(Mt9681GameSteps.steps()), 1)).startsWith("nothing sent");
        assertThat(vendor.writes()).isEmpty();
    }

    @Test
    void theUsersOwnValuesOfTheGamePictureLeadOverTheStyle() {
        GamePicture.installOwn(new Mem());
        GameWrites w = on(Mt9681GameSteps.steps());
        vendor.has.put("pic", 2);
        GamePicture.edited(1, 1, false);
        assertThat(reassert(w, 1)).contains("no pic");
        assertThat(vendor.writes()).containsExactly("vrr=0", "contrast=0").inOrder();
        speed(w, GameState.TOP);
        lane.run(5_000);
        assertWithMessage("after a speed too").that(vendor.writes()).doesNotContain("pic=2");
        List<String> line = new ArrayList<>();
        w.styleAgain(1, line::add);
        lane.run(5_000);
        assertWithMessage("a reset of the picture mode sends it").that(vendor.writes()).contains("pic=2");
        assertThat(line).containsExactly("sent pic | game mode [0, 0, 3], style 2");
        vendor.has.put("hdr", 0);
        reassert(w, 1);
        assertWithMessage("the user has changed nothing for SDR").that(vendor.writes()).contains("pic=2");
        vendor.has.put("hdr", 1);
        item(w, GameItem.PICTURE, 3);
        vendor.calls();
        reassert(w, 1);
        assertWithMessage("a style just picked leads again").that(vendor.writes()).contains("pic=3");
    }

    private String hdrKeep(GameWrites w) {
        List<String> line = new ArrayList<>();
        w.hdrKeep(1, line::add);
        lane.run(5_000);
        assertThat(line).hasSize(1);
        return line.get(0);
    }

    @Test
    void theHdrPickComesBackAfterTheVendorsOwnStart() {
        Mem mem = new Mem();
        GameHdr.install(mem);
        vendor.has.put("mapping", 1);
        GameWrites w = on(Mt9681GameSteps.steps());
        assertThat(hdrKeep(w)).startsWith("kept");
        assertWithMessage("nothing is read without a pick").that(vendor.calls()).isEmpty();
        mem.pick = GameHdr.HGIG;
        assertThat(hdrKeep(w)).startsWith("back to HGiG");
        assertThat(vendor.writes()).containsExactly("mapping=0", "hgig=1").inOrder();
        assertThat(hdrKeep(w)).startsWith("kept");
        vendor.has.putAll(Map.of("mapping", 1, "hgig", 0));
        vendor.has.put("source", 2);
        assertThat(hdrKeep(w)).startsWith("could not");
        vendor.has.put("source", 1);
        vendor.deaf.addAll(Set.of("mapping", "hgig"));
        vendor.calls();
        assertThat(hdrKeep(w)).startsWith("could not");
        assertThat(mem.pick).isEqualTo(GameHdr.HGIG);
        vendor.calls();
        hdrKeep(w);
        assertWithMessage("closed now").that(vendor.writes()).isEmpty();
    }

    /** Where the game menu has no HDR item, the pick is the row of the tone mapping. */
    @Test
    void theToneMappingComesBackWithoutAnHdrItem() {
        Mem mem = new Mem();
        GameHdr.install(mem);
        mem.pick = GameHdr.MAPPING;
        GameWrites w = on(StockSteps.hidl());
        assertThat(hdrKeep(w)).isEqualTo("back to tone mapping (vendor had off)");
        assertThat(vendor.writes()).containsExactly("mapping=1");
        vendor.has.put("mapping", 0);
        vendor.deaf.add("mapping");
        assertThat(hdrKeep(w)).isEqualTo("could not set tone mapping (vendor had off)");
        vendor.silent.add("game");
        assertThat(hdrKeep(w)).isEqualTo("nothing sent: the game mode does not answer");
        lane.away = true;
        assertThat(hdrKeep(w)).isEqualTo("nothing sent: the HAL is away");
    }

    /** The HAL goes away while the vendor applies what it got. */
    @Test
    void whatIsSentAgainEndsWithTheHal() {
        vendor.has.put("vrr", 1);
        vendor.written = () -> {
            vendor.silent.add("vrr");
            lane.away = true;
        };
        assertThat(reassert(on(Mt9681GameSteps.steps()), 1)).isEqualTo("the HAL went away | not read");
        assertThat(vendor.writes()).containsExactly("vrr=1");
    }

    @Test
    void oneCallThatGetsLostStopsNoOther() {
        vendor.has.putAll(Map.of("vrr", 1, "pic", 2));
        vendor.lost.add("vrr");
        assertThat(reassert(on(Mt9681GameSteps.steps()), 1)).isEqualTo("sent pic | game mode [0, 0, 0], style 2");
        assertThat(lane.log()).contains("vrr again: java.lang.IllegalStateException: vrr got lost");
        assertThat(vendor.writes()).containsExactly("vrr=1", "pic=2", "contrast=0").inOrder();
    }

    // ================================================================== a report of a user is read by these lines

    @Test
    void theLogTellsWhatBecameOfASpeed() {
        speed(on(StockSteps.hidl()), GameState.TOP_HFR);
        lane.run(5_000);
        assertThat(lane.log()).containsExactly("speed 2 on HDMI 1 -> true, reads 2");
        vendor.yes = false;
        vendor.silent.add("speed");
        speed(on(StockSteps.hidl()), GameState.BASIC);
        lane.run(7_000);
        assertThat(lane.log()).containsExactly("speed 0 on HDMI 1 -> false, reads nothing");
        vendor.lost.add("speed");
        speed(on(StockSteps.hidl()), GameState.BASIC);
        lane.run(7_000);
        assertThat(lane.log()).containsExactly("game speed: java.lang.IllegalStateException: speed got lost");
        on(StockSteps.hidl()).speed(now -> 7, 1, (h, back) -> { throw new IllegalStateException("the menu is gone"); });
        lane.run(5_000);
        assertThat(lane.log()).containsExactly("game speed: not sent, speed 7", "after a write: java.lang.IllegalStateException: the menu is gone").inOrder();
    }

    @Test
    void theLogTellsWhatASpeedWentWithout() {
        vendor.silent.add("vrr");
        speed(on(StockSteps.aidl()), GameState.BASIC_HFR);
        lane.run(5_000);
        assertThat(lane.log().get(0)).isEqualTo("VRR before the game speed: java.lang.IllegalStateException: vrr does not answer");
        vendor.silent.add("keystone");
        speed(on(StockSteps.hidl()), GameState.TOP);
        lane.run(5_000);
        assertThat(lane.log().get(1)).startsWith("top speed without the keystone reset: ");
        vendor.silent.clear();
        vendor.lost.add("keystone");
        speed(on(StockSteps.hidl()), GameState.TOP);
        lane.run(5_000);
        assertThat(lane.log().get(1)).isEqualTo("keystone reset after top speed: java.lang.IllegalStateException: keystone got lost");
        assertWithMessage("the speed is there all the same").that(ends).containsExactly(GameState.BASIC_HFR, GameState.TOP, GameState.TOP).inOrder();
    }

    @Test
    void theLogTellsWhyAnItemWasNotSent() {
        GameWrites w = on(Mt9681GameSteps.steps());
        w.item(GameItem.VRR, 1, 1, (h, back) -> { });
        lane.run(5_000);
        assertThat(lane.log()).containsExactly("VRR=1: not sent, its getter has not answered in this boot");
        vendor.deaf.add("vrr");
        item(w, GameItem.VRR, 1);
        assertThat(lane.log()).containsExactly("VRR=1 on HDMI 1: reads 0");
        item(w, GameItem.VRR, 1);
        assertThat(lane.log()).containsExactly("VRR=1: not sent, a read-back disagreed in this boot");
        vendor.has.put("ar", 2);
        assertThat(w.shift(vendor, GameWrites.SHIFT_RESET, 1, 0)).isNull();
        assertThat(lane.log()).containsExactly("screen shift 2: only with 21:9 and 32:9, not with 2");
    }

    @Test
    void theLogTellsWhatAStyleBrought() {
        item(on(Mt9681GameSteps.steps()), GameItem.PICTURE, 2);
        assertThat(lane.log()).containsExactly("PICTURE=2 on HDMI 1: reads 2", "3 values of the picture settings are those of style 2").inOrder();
        assertWithMessage("an open menu reads them").that(lane.moved).isEqualTo(1);
        vendor.silent.add("contrast");
        item(new GameWrites(lane, Mt9681GameSteps.steps(), (style, port) -> { throw new IllegalStateException("no table"); }), GameItem.PICTURE, 3);
        assertThat(lane.log()).containsExactly("dynamic contrast after the style: java.lang.IllegalStateException: contrast does not answer",
                "PICTURE=3 on HDMI 1: reads 3", "the values of the style: java.lang.IllegalStateException: no table").inOrder();
        assertThat(lane.moved).isEqualTo(1);
    }

    @Test
    void theLogTellsThatAPickIsNotKept() {
        GameWrites w = on(Mt9681GameSteps.steps());
        w.read(vendor, 1);
        vendor.silent.add("game");
        w.item(GameItem.HDR, GameHdr.MAPPING, 1, (h, back) -> ends.add(back));
        lane.run(5_000);
        assertThat(ends).containsExactly(GameHdr.MAPPING);
        assertThat(lane.log()).contains("the HDR pick is not kept: java.lang.IllegalStateException: the game mode does not answer");
    }

    // ================================================================== the screen shift

    @Test
    void aWidePictureMovesWithinThePanel() {
        GameWrites w = on(Mt9681GameSteps.steps());
        vendor.has.put("ar", 5);
        vendor.area = new int[] {8, 257, 3832, 1646};
        assertThat(w.shift(vendor, GameWrites.SHIFT_READ, 1, 0)).isEqualTo(new int[] {8, 257, 3832, 1646, 2160});
        assertThat(vendor.writes()).isEmpty();
        assertThat(w.shift(vendor, GameWrites.SHIFT_MOVE, 1, 262)[1]).isEqualTo(262);
        assertThat(vendor.writes()).containsExactly("area=8,262,3832,1646");
        for (int top : new int[] {-1, 515}) assertThat(w.shift(vendor, GameWrites.SHIFT_MOVE, 1, top)).isNull();
        assertThat(vendor.writes()).isEmpty();
        for (int top : new int[] {0, 514}) assertThat(w.shift(vendor, GameWrites.SHIFT_MOVE, 1, top)[1]).isEqualTo(top);
        vendor.writes();
        assertThat(w.shift(vendor, GameWrites.SHIFT_RESET, 1, 0)[1]).isEqualTo(257);
        assertThat(vendor.writes()).containsExactly("area of 5");
    }

    @Test
    void anythingElseIsNotShifted() {
        GameWrites w = on(Mt9681GameSteps.steps());
        for (int ratio : new int[] {2, 1, 3}) {
            vendor.has.put("ar", ratio);
            assertThat(w.shift(vendor, GameWrites.SHIFT_RESET, 1, 0)).isNull();
        }
        vendor.has.put("ar", 6);
        assertThat(w.shift(vendor, GameWrites.SHIFT_RESET, 2, 0)).isNull();
        vendor.area = null;
        assertThat(w.shift(vendor, GameWrites.SHIFT_MOVE, 1, 100)).isNull();
        for (int lines : new int[] {0, 2161}) {
            vendor.area = new int[] {0, 0, 3840, lines};
            assertThat(w.shift(vendor, GameWrites.SHIFT_READ, 1, 0)).isNull();
        }
        for (int lines : new int[] {1, 2160}) {
            vendor.area = new int[] {0, 0, 3840, lines};
            assertThat(w.shift(vendor, GameWrites.SHIFT_READ, 1, 0)[3]).isEqualTo(lines);
        }
        vendor.area = new int[] {0, 257, 3840, 1646};
        for (int lines : new int[] {0, 4320}) {
            vendor.has.put("lines", lines);
            assertThat(w.shift(vendor, GameWrites.SHIFT_READ, 1, 0)).isNull();
        }
        vendor.has.put("lines", 2160);
        assertWithMessage("the Z9X").that(on(StockSteps.hidl()).shift(vendor, GameWrites.SHIFT_READ, 1, 0)).isNull();
        assertThat(vendor.writes()).isEmpty();
    }
}
