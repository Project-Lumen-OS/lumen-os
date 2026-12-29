// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** A command becomes a value that this projector has. */
final class MenuOrdersTest {
    private MenuState now;
    private final FeatureStore store = new FeatureStore(new ProjectorFeatures() {
        @Override public Set<FeatureId> implemented() { return Set.of(FeatureId.LAMP, FeatureId.EYE, FeatureId.PICTURE_MODE); }
        @Override public boolean ready() { return true; }
        @Override public void read(Consumer<MenuState> cb) { cb.accept(now); }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) { throw new AssertionError("only the value is asked for"); }
        @Override public void run(FeatureId f, Consumer<Result> cb) { throw new AssertionError(); }
        @Override public boolean open(FeatureId screen, Runnable back) { throw new AssertionError(); }
    }, MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {\"lamp\": {\"min\": 1, \"max\": 10},"
            + "\"eye\": {\"options\": [\"off\", \"follow\", \"rest\"]}, \"picture.mode\": {\"options\": [\"standard\", \"cinema\", \"sport\"]}},"
            + "\"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}"), List.of(), new FeatureStore.Threads() {
        @Override public void main(Runnable r) { r.run(); }
        @Override public void later(Runnable r, long ms) { }
        @Override public void work(Runnable r) { r.run(); }
        @Override public long now() { return 1_000; }
        @Override public boolean setupDone() { return true; }
    }, (f, v) -> { });

    private void means(String said, String value) {
        store.refresh();
        assertWithMessage(said).that(MenuOrders.value(Commands.parse(said), store)).isEqualTo(value);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "яркость 7 | 7",
            "яркость 70 | 7",
            "яркость 75% | 8",
            "яркость 5% | 1",
            "яркость 10 | 10",
            "яркость на максимум | 10",
            "яркость на минимум | 1",
            "сделай ярче | 9",
            "намного ярче | 10",
            "сделай темнее | 7",
            "намного темнее | 5"})
    void theLightGoesToALevelThatItHas(String said, String level) {
        now = MenuState.builder().number(FeatureId.LAMP, 8).build();
        means(said, level);
    }

    /** Something holds the light below its end: the voice goes no higher than the slider does. */
    @Test
    void theLightStaysUnderItsLimit() {
        now = MenuState.builder().number(FeatureId.LAMP, 5).top(FeatureId.LAMP, 6).build();
        means("яркость на максимум", "6");
        means("намного ярче", "6");
        means("яркость 9", "6");
    }

    @Test
    void moreOfAnUnknownLevelIsNothing() {
        means("сделай ярче", null);
        now = MenuState.builder().put(FeatureId.PICTURE_MODE, "sport").build();
        means("сделай ярче", null);
        means("яркость 3", "3");
    }

    @Test
    void theFirstModeThatTheProjectorHasIsMeant() {
        now = MenuState.builder().number(FeatureId.LAMP, 5).build();
        means("режим кино", "cinema");
        means("режим спорт", "sport");
        means("режим офис", null);
        now = MenuState.builder().options(FeatureId.PICTURE_MODE, List.of("movie", "cinema")).build();
        means("режим кино", "movie");
        means("режим спорт", null);
    }

    /** On is the first mode for a protection that is off, and nothing else for one that runs: another mode could protect less. */
    @Test
    void theEyeProtectionIsNeverMadeWeaker() {
        now = MenuState.builder().put(FeatureId.EYE, "off").build();
        means("включи защиту глаз", "follow");
        now = MenuState.builder().put(FeatureId.EYE, "rest").build();
        means("включи защиту глаз", "rest");
        now = MenuState.builder().number(FeatureId.LAMP, 5).build();
        means("включи защиту глаз", null);
        now = MenuState.builder().put(FeatureId.EYE, "off").options(FeatureId.EYE, List.of("off")).build();
        means("включи защиту глаз", null);
        assertThat(MenuOrders.row(Commands.parse("выключи защиту глаз"))).isNull();
    }

    @Test
    void otherCommandsAreAboutNoRow() {
        assertThat(MenuOrders.row(Commands.parse("пауза"))).isNull();
        assertThat(MenuOrders.row(Commands.parse("сделай темнее"))).isEqualTo(FeatureId.LAMP);
        assertThat(MenuOrders.row(Commands.parse("игровой режим"))).isEqualTo(FeatureId.GAME_MODE);
    }
}
