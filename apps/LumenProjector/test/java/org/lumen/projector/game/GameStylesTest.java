// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.projector.panel.StockSteps;
import org.lumen.x50.projector.Mt9681Steps;

/**
 * The style of the game picture and the rows of the picture settings: they say what is on the screen, on every family with a game menu, over a vendor
 * that has two layers and does not take the same style twice.
 */
public final class GameStylesTest {
    private static final int SDR = 0, RPG = 2, RTS = 3, SHARPNESS = 3, GREEN = 5;
    private static final Map<String, GameSteps> FAMILIES = Map.of("MT9681", Mt9681Steps.steps(), "Z9X, RS 20 and T10", StockSteps.hidl(), "Z9X HB", StockSteps.aidl());
    private GameVendor.Lane lane;
    private GameVendor vendor;

    @BeforeEach
    void store() {
        Map<String, Integer> kept = new HashMap<>();
        GamePicture.installOwn(new GamePicture.Store() {
            @Override public int get(String key) { return kept.getOrDefault(key, GamePicture.NONE); }
            @Override public void put(String key, int value) { if (value == GamePicture.NONE) kept.remove(key); else kept.put(key, value); }
            @Override public Set<String> keys() { return Set.copyOf(kept.keySet()); }
        });
    }

    @AfterEach
    void noStore() { GamePicture.installOwn(null); }

    private void everyFamily(BiConsumer<String, GameWrites> test) {
        FAMILIES.forEach((name, steps) -> {
            lane = new GameVendor.Lane();
            vendor = new GameVendor(lane);
            vendor.has.put("hdr", SDR);
            GamePicture.styled(1);
            test.accept(name, new GameWrites(lane, steps, GameVendor::styles));
        });
    }

    private void pick(GameWrites w, int style) {
        w.read(vendor, 1);
        w.item(GameItem.PICTURE, style, 1, (h, back) -> { });
        lane.run(5_000);
    }

    /** The user moves a slider of the picture settings in the game. */
    private void edit(int item, int value) {
        vendor.picture.setSingle(item, value);
        GamePicture.edited(1, SDR, false);
        vendor.picture.calls();
    }

    private void isOnTheScreen(String when, int style) {
        assertWithMessage(when + ": the rows").that(vendor.picture.kept).isEqualTo(GameVendor.STYLES[style]);
        assertWithMessage(when + ": the picture").that(vendor.picture.screen).isEqualTo(GameVendor.STYLES[style]);
    }

    @Test
    void theRowsSayWhatAPickedStyleHasPutOnTheScreen() {
        everyFamily((name, w) -> {
            pick(w, RPG);
            isOnTheScreen(name, RPG);
            assertWithMessage(name + ": only what is another one").that(vendor.picture.calls()).containsExactly("3=30", "5=36", "6=34").inOrder();
            assertWithMessage(name + ": an open menu reads them").that(lane.moved).isEqualTo(1);
            pick(w, RTS);
            isOnTheScreen(name, RTS);
        });
    }

    /** Before, the values of the user came back at both, and the game menu went on naming the style. */
    @Test
    void aPickedStyleStaysAfterHomeAndAfterTheGameModeWasOff() {
        everyFamily((name, w) -> {
            edit(GREEN, 18);
            edit(SHARPNESS, 80);
            pick(w, RPG);
            vendor.picture.leaves();
            isOnTheScreen(name + ", Home and back", RPG);
            vendor.picture.load();
            isOnTheScreen(name + ", the game mode off and on", RPG);
        });
    }

    @Test
    void aValueThatTheUserMovesOnAStyleStaysWithTheRestOfIt() {
        everyFamily((name, w) -> {
            pick(w, RPG);
            edit(GREEN, 18);
            vendor.picture.leaves();
            w.reassert(1, line -> { });
            lane.run(5_000);
            int[] want = GameVendor.STYLES[RPG].clone();
            want[GREEN] = 18;
            assertWithMessage(name).that(vendor.picture.screen).isEqualTo(want);
            assertWithMessage(name).that(vendor.picture.kept).isEqualTo(want);
        });
    }

    /** The vendor says "same" to it and does nothing. */
    @Test
    void theSameStylePickedAgainGivesItsLookBack() {
        everyFamily((name, w) -> {
            pick(w, RPG);
            edit(GREEN, 18);
            pick(w, RPG);
            isOnTheScreen(name, RPG);
        });
    }

    /** Another kind of signal has values of its own, which the vendor loads; it does not take the style again for it. */
    @Test
    void anotherSignalGetsTheStyleToo() {
        everyFamily((name, w) -> {
            pick(w, RPG);
            vendor.picture.kept = new int[] {50, 50, 50, 0, 50, 50, 50, 50, 50, 50};
            vendor.picture.load();
            w.reassert(1, line -> { });
            lane.run(5_000);
            isOnTheScreen(name + ", HDR10", RPG);
            assertThat(vendor.picture.calls()).isNotEmpty();
            w.reassert(1, line -> { });
            lane.run(5_000);
            assertWithMessage(name + ": nothing twice").that(vendor.picture.calls()).isEmpty();
        });
    }

    @Test
    void whatTheTableOrTheModelDoesNotHaveIsLeftAlone() {
        everyFamily((name, w) -> {
            pick(new GameWrites(lane, FAMILIES.get(name), (style, port) -> null), RPG);
            assertWithMessage(name + ": no table").that(vendor.picture.calls()).isEmpty();
            assertThat(lane.moved).isEqualTo(0);
            pick(new GameWrites(lane, FAMILIES.get(name), (style, port) -> new int[] {-1, -1, -1, 50, -1, 36, 34, 50, 50, 50}), RTS);
            assertWithMessage(name + ": a table that does not tell all").that(vendor.picture.calls()).containsExactly("5=36", "6=34");
            vendor.picture.noWhite = true;
            vendor.picture.kept[SHARPNESS] = 101;
            pick(w, 0);
            assertWithMessage(name + ": no white balance, no plausible sharpness").that(vendor.picture.calls()).containsExactly("2=55");
        });
    }

    /** The table of every style has a dynamic contrast, which the vendor puts on without asking the switch. */
    @Test
    void theDynamicContrastStaysAsTheUserHasIt() {
        everyFamily((name, w) -> {
            for (int user : new int[] {0, 1}) {
                vendor.has.put("contrast", user);
                pick(w, user == 0 ? RPG : RTS);
                assertWithMessage(name + ", " + user).that(vendor.has.get("contrast in the picture")).isEqualTo(user);
            }
        });
    }
}
