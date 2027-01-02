// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;
import org.lumen.aipq.DolbyScreen;
import org.lumen.aipq.DynamicBlack;
import org.lumen.aipq.HdrScreen;
import org.lumen.aipq.StyleFilter;
import org.lumen.menu.ElderColorRule;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.hal.ColorSpace;
import org.lumen.projector.picture.ModelTables;
import org.lumen.xgimi.serial.SerialId;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

/** The options of the gmpf menus: the finished menu of every model against the tables, and the values that the vendor gets. */
public final class GmpfTablesTest {
    private static final Map<String, GmpfStock> MODELS = Map.of("g0082", HidlStock.STOCK, "g0063", HidlStock.STOCK, "g0070", HidlStock.STOCK,
            "g0130", new AidlStock(f -> true), "g0147", new AidlStock(f -> !off("g0147").contains(f)),
            "g0113", new AidlStock(f -> !off("g0113").contains(f)));
    /** Lists of the model's own file (ModelPictureModesTest) and of Android's sound output. */
    private static final List<FeatureId> ELSEWHERE = List.of(FeatureId.PICTURE_MODE, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_CUSTOM_BASE,
            FeatureId.SOUND_OUTPUT, FeatureId.SOUND_FORMAT, FeatureId.EYE);

    /** What the row of this model in the table of its line switches off. */
    private static List<String> off(String model) {
        return ModelTables.text("devices/" + model + "/hal/model_features.tsv").lines().filter(l -> l.startsWith(model.toUpperCase(java.util.Locale.ROOT) + "\t"))
                .flatMap(l -> List.of(l.split("\\s+")).stream().skip(1)).toList();
    }

    private static Map<FeatureId, List<String>> lists(GmpfStock stock) {
        Map<FeatureId, List<String>> out = new HashMap<>();
        List<GmpfTables.Table> tables = new ArrayList<>(GmpfTables.ALL);
        tables.add(stock.speeds());
        for (GmpfTables.Table t : tables) out.put(t.feature, new ArrayList<>(t.wires.keySet()));
        out.put(FeatureId.SOUND_ENHANCEMENT, GmpfTables.ENHANCEMENTS);
        out.put(FeatureId.EYE_ELDER_COLOR, List.of(ElderColorRule.TOKENS));
        out.put(FeatureId.PROJECTION_MODE, tokens(Placement.values(), p -> p.token));
        out.put(FeatureId.PICTURE_3D, tokens(ThreeDMode.values(), m -> m.token));
        out.put(FeatureId.PICTURE_STYLE_FILTER, List.of(StyleFilter.ORIGINAL, StyleFilter.FILTER));
        out.put(FeatureId.PICTURE_DV_SCREEN_SIZE, numbers(DolbyScreen::isSize));
        out.put(FeatureId.PICTURE_DV_SCREEN_GAIN, numbers(DolbyScreen::isGain));
        out.put(FeatureId.PICTURE_HDR_SCREEN_SIZE, numbers(HdrScreen.GMPF::isSize));
        out.put(FeatureId.PICTURE_HDR_SCREEN_GAIN, numbers(DolbyScreen::isGain));
        out.put(FeatureId.SERIAL_ID_GROUP, List.of(SerialId.groups()));
        out.put(FeatureId.SERIAL_ID_NUMBER, List.of(SerialId.numbers()));
        out.put(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL, List.of(DynamicBlack.token(1), DynamicBlack.token(2), DynamicBlack.token(3)));
        return out;
    }

    private static List<String> numbers(IntPredicate list) { return IntStream.rangeClosed(0, 1_000).filter(list).mapToObj(String::valueOf).toList(); }

    private static <T> List<String> tokens(T[] all, java.util.function.Function<T, String> token) {
        List<String> out = new ArrayList<>();
        for (T t : all) out.add(token.apply(t));
        return out;
    }

    @Test
    void everyListOfEveryMenuHasItsTable() {
        MODELS.forEach((model, stock) -> {
            MenuProfile menu = ModelTables.menu(model);
            Map<FeatureId, List<String>> lists = lists(stock);
            for (FeatureId f : menu.features()) {
                if (f.own()) continue;
                assertWithMessage(model + ": the adapter has " + f).that(stock.features()).contains(f);
                if (f.kind != FeatureKind.CHOICE || ELSEWHERE.contains(f)) continue;
                assertWithMessage(model + " " + f).that(lists).containsKey(f);
                if (f == FeatureId.PICTURE_3D) assertWithMessage(model + " " + f).that(lists.get(f)).containsAtLeastElementsIn(menu.options(f));
                else if (f == FeatureId.PICTURE_GAMUT && model.equals("g0147")) assertWithMessage("the stock of the Z6X Pro has no Adobe RGB").that(menu.options(f)).containsExactly("native", "bt2020", "p3", "bt709").inOrder();
                else assertWithMessage(model + " " + f).that(menu.options(f)).containsExactlyElementsIn(lists.get(f));
            }
        });
    }

    @Test
    void everyOptionGoesOutWithTheValueOfTheVendorAndComesBack() {
        assertThat(GmpfTables.MEMC.wires).containsExactly("off", 0, "low", 1, "medium", 2, "high", 3);
        assertThat(GmpfTables.ASPECT.wires).containsExactly("auto", 2, "r16_9", 1, "r4_3", 0, "original", 4);
        assertThat(GmpfTables.HDMI_RANGE.wires).containsExactly("auto", 0, "full", 1, "limited", 2);
        assertThat(GmpfTables.EDID.wires).containsExactly("compat", 0, "enhanced", 1);
        assertThat(GmpfTables.SOUND_MODE.wires).containsExactly("ai", 3, "movie", 1, "music", 2, "sports", 12, "karaoke", 4);
        assertThat(GmpfTables.GAME_MODE.wires).containsExactly("off", 0, "on", 1, "auto", 2);
        assertThat(GmpfTables.ALLM.wires).containsExactly("signal", 1, "device", 0);
        assertThat(GmpfTables.GAMUT.wires).containsExactly("native", 4, "bt2020", 1, "adobe", 7, "p3", 2, "bt709", 3).inOrder();
        assertThat(GmpfTables.GAMMA.wires).containsExactly("bt1886", 10, "st2084", 11, "hlg", 12, "manual", 4);
        assertThat(GmpfTables.GAMMA_INDEX.wires.values()).containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8).inOrder();
        assertThat(GmpfTables.LOCAL_CONTRAST.wires).containsExactly("off", 0, "low", 1, "medium", 2, "high", 3);
        assertThat(GmpfTables.NOISE.wires).containsExactly("off", 0, "low", 1, "medium", 2, "high", 3, "auto", 4);
        assertThat(GmpfTables.COLORS.wires.values()).containsExactly(0, 1, 2, 3, 4, 5, 6).inOrder();
        GmpfTables.LEVELS.wires.forEach((token, percent) -> assertThat(token).isEqualTo(String.valueOf(percent)));
        for (ColorSpace c : ColorSpace.values()) assertThat(GmpfTables.colorSpace(GmpfTables.GAMUT.token(c.wire))).isEqualTo(c);
        assertThat(GmpfTables.colorSpace("srgb")).isNull();
        assertThat(HidlStock.STOCK.speeds().wires).containsExactly("basic", 0, "basic_hfr", 1, "top_speed", 3, "top_speed_hfr", 2);
        assertThat(new AidlStock(f -> true).speeds().wires).containsExactly("basic_hfr", 1, "top_speed_hfr", 2);
        for (String z6x : List.of("g0147", "g0113")) assertThat(MODELS.get(z6x).speeds().wires).containsExactly("basic", 0, "top_speed", 3);
        for (GmpfTables.Table t : GmpfTables.ALL) t.wires.forEach((token, wire) -> assertThat(t.token(wire)).isEqualTo(token));
        assertThat(GmpfTables.MEMC.token(4)).isNull();
        assertThat(GmpfTables.MEMC.token(null)).isNull();
        assertThat(GmpfTables.MEMC.wire("max")).isNull();
    }

    @Test
    void theLightEndsBelowTheStepOfBoost() {
        MODELS.keySet().forEach(model -> {
            MenuProfile menu = ModelTables.menu(model);
            assertWithMessage(model).that(menu.number(FeatureId.LAMP, "min", GmpfTables.LIGHT_MIN)).isEqualTo(GmpfTables.LIGHT_MIN);
            assertWithMessage(model).that(menu.number(FeatureId.LAMP, "max", GmpfTables.LIGHT_MAX)).isEqualTo(GmpfTables.LIGHT_MAX);
            if (menu.has(FeatureId.BOOST)) assertWithMessage(model).that(menu.number(FeatureId.BOOST, "level", 0)).isEqualTo(GmpfTables.LIGHT_MAX + 1);
        });
    }
}
