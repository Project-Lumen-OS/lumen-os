// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** CustomModes: the picture modes of the user in the setting that the stock keeps them in, and their rows in the menu. */
final class CustomModesTest {
    private static final List<String> HB = Arrays.asList("ai", "standard", "sport", "color_accuracy", "hdr_vivid", "performance");

    private final CustomModes two = of("Кино ночью", 40, "Day \"2\"", 41);

    private static CustomModes of(Object... nameValue) {
        CustomModes m = CustomModes.NONE;
        for (int i = 0; i < nameValue.length; i += 2) m = m.plus(new CustomMode((String) nameValue[i], (Integer) nameValue[i + 1]));
        return m;
    }

    private static CustomModes tenModes() {
        CustomModes m = CustomModes.NONE;
        for (int i = 0; i < 10; i++) m = m.plus(new CustomMode("m" + i, 50 + i));
        return m;
    }

    @Test void theStockSettingIsReadAndWrittenInItsOwnForm() {
        assertWithMessage("json is the stock gson form")
                .that(two.json()).isEqualTo("[{\"pictureName\":\"Кино ночью\",\"value\":40},{\"pictureName\":\"Day \\\"2\\\"\",\"value\":41}]");
        assertWithMessage("json reads back equal").that(two).isEqualTo(CustomModes.parse(two.json()));
        assertWithMessage("stock gson with spaces and escapes")
                .that(CustomModes.parse(" [ { \"value\" : 7 , \"pictureName\" : \"A\\u0042\\n\" } ] ") ).isEqualTo(of("AB\n", 7));
        assertWithMessage("an unknown key is skipped")
                .that(CustomModes.parse("[{\"pictureName\":\"x\",\"extra\":\"y\",\"n\":3,\"value\":5}]")).isEqualTo(of("x", 5));
        assertWithMessage("empty and null are no modes")
                .that(CustomModes.parse("").size() == 0 && CustomModes.parse(null).size() == 0 && CustomModes.parse("[]").size() == 0).isTrue();
        assertWithMessage("a broken value is no modes")
                .that(CustomModes.parse("[{\"pictureName\":\"x\",\"value\":}").size() == 0 && CustomModes.parse("{\"a\":1}").size() == 0
                        && CustomModes.parse("[{\"pictureName\":\"x").size() == 0).isTrue();
        assertWithMessage("an entry without a name or value is dropped")
                .that(CustomModes.parse("[{\"value\":3},{\"pictureName\":\"b\",\"value\":4}]")).isEqualTo(of("b", 4));
        assertWithMessage("NONE writes []").that(CustomModes.NONE.json()).isEqualTo("[]");
        assertWithMessage("a control character is escaped").that(CustomModes.parse(of("a\u0001", 1).json())).isEqualTo(of("a\u0001", 1));
    }

    @Test void theIdAndTheNameAreUnique() {
        assertWithMessage("same id twice is refused").that(two.plus(new CustomMode("other", 40)) == two).isTrue();
        assertWithMessage("same name twice is refused").that(two.plus(new CustomMode("Кино ночью", 50)) == two).isTrue();
        assertWithMessage("a negative id is refused").that(two.plus(new CustomMode("neg", -1)) == two).isTrue();
        assertWithMessage("added at the end").that(two.plus(new CustomMode("z", 3)).json()).endsWith("{\"pictureName\":\"z\",\"value\":3}]");
        assertWithMessage("minus removes only that id").that(two.minus(40).equals(of("Day \"2\"", 41)) && two.minus(99) == two).isTrue();
        assertWithMessage("of(value) and of(token)")
                .that(two.of(41).name.equals("Day \"2\"") && two.of("custom_40").value == 40 && two.of("custom_9") == null && two.of("sport") == null
                        && two.of(null) == null).isTrue();
    }

    @Test void theWordOfAMode() {
        assertWithMessage("token form").that(CustomModes.token(40)).isEqualTo("custom_40");
        assertWithMessage("value of a token").that(CustomModes.value("custom_40") == 40 && CustomModes.value("custom_0") == 0).isTrue();
        assertWithMessage("no value for other tokens")
                .that(CustomModes.value("sport") == null && CustomModes.value("custom_") == null && CustomModes.value("custom_-1") == null
                        && CustomModes.value("custom_4x") == null && CustomModes.value("custom_1234567890") == null && CustomModes.value(null) == null).isTrue();
    }

    @Test void aNameIsCheckedAndCutAsInTheStock() {
        assertWithMessage("empty name").that(two.check("") == NameCheck.EMPTY && two.check(null) == NameCheck.EMPTY).isTrue();
        assertWithMessage("taken name").that(two.check("Кино ночью")).isEqualTo(NameCheck.TAKEN);
        assertWithMessage("new name").that(two.check("Кино")).isEqualTo(NameCheck.OK);
        assertWithMessage("24 latin letters fit, 25 do not")
                .that(CustomModes.fits("abcdefghijklmnopqrstuvwx") && !CustomModes.fits("abcdefghijklmnopqrstuvwxy")).isTrue();
        assertWithMessage("a Chinese character counts 3")
                .that(CustomModes.nameLength("影") == 3 && CustomModes.fits("影影影影影影影影") && !CustomModes.fits("影影影影影影影影a")).isTrue();
        assertWithMessage("a Cyrillic letter counts 3 and eats the next byte")
                .that(CustomModes.nameLength("Ж") == 3 && CustomModes.nameLength("ЖЖ") == 6 && CustomModes.nameLength("ЖЖЖ") == 6
                        && CustomModes.nameLength("Жa") == 3).isTrue();
        assertWithMessage("stock limit numbers")
                .that(CustomModes.NAME_MAX == 24 && CustomModes.MAX == 10 && "customize_data_key".equals(CustomModes.SETTING)).isTrue();
    }

    @Test void tenModesAreAll() {
        CustomModes ten = tenModes();
        assertWithMessage("nine modes are not full").that(ten.minus(59).full()).isFalse();
        assertWithMessage("ten modes are full").that(ten.full() && ten.size() == 10).isTrue();
    }

    @Test void theModesOfTheUserFollowThoseOfTheStock() {
        MenuState st = MenuState.builder().put(FeatureId.PICTURE_MODE, "custom_41").build();
        MenuState part = two.rows(HB, st);
        assertWithMessage("user modes follow the stock modes")
                .that(part.options(FeatureId.PICTURE_MODE)).isEqualTo(Arrays.asList("ai", "standard", "sport", "color_accuracy", "hdr_vivid", "performance", "custom_40", "custom_41"));
        assertWithMessage("their names label them").that(part.label(FeatureId.PICTURE_MODE, "custom_40")).isEqualTo("Кино ночью");
        assertWithMessage("a user mode in use shows base and delete")
                .that(!part.hidden(FeatureId.PICTURE_CUSTOM_BASE) && !part.hidden(FeatureId.PICTURE_CUSTOM_DELETE)
                        && !part.hidden(FeatureId.PICTURE_CUSTOM_NEW)).isTrue();
        MenuState stock = two.rows(HB, MenuState.builder().put(FeatureId.PICTURE_MODE, "sport").build());
        assertWithMessage("a stock mode hides base and delete")
                .that(stock.hidden(FeatureId.PICTURE_CUSTOM_BASE) && stock.hidden(FeatureId.PICTURE_CUSTOM_DELETE)).isTrue();
        MenuState orphan = two.rows(HB, MenuState.builder().put(FeatureId.PICTURE_MODE, "custom_77").build());
        assertWithMessage("an id the list does not name is no user mode")
                .that(orphan.hidden(FeatureId.PICTURE_CUSTOM_BASE) && orphan.hidden(FeatureId.PICTURE_CUSTOM_DELETE)).isTrue();
        assertWithMessage("a full list hides the Custom entry").that(tenModes().rows(HB, st).hidden(FeatureId.PICTURE_CUSTOM_NEW)).isTrue();
        MenuState sub = MenuState.builder().options(FeatureId.PICTURE_MODE, Arrays.asList("standard", "sport")).build();
        assertWithMessage("the device's runtime subset stays first")
                .that(two.rows(HB, sub).options(FeatureId.PICTURE_MODE) ).isEqualTo(Arrays.asList("standard", "sport", "custom_40", "custom_41"));
        assertWithMessage("no modes: only the stock modes").that(CustomModes.NONE.rows(HB, st).options(FeatureId.PICTURE_MODE)).isEqualTo(HB);
        assertWithMessage("merged over the read state the value stays").that(st.with(part).get(FeatureId.PICTURE_MODE)).isEqualTo("custom_41");
    }
}
