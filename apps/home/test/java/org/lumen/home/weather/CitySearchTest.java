// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.weather;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Which city a typed name means, in every alphabet that people type it in (CitySearch). */
public final class CitySearchTest {
    @Test
    void queries() {
        assertWithMessage("too short").that(show(CitySearch.queries("M", "en"))).isEqualTo("[]");
        assertWithMessage("null").that(show(CitySearch.queries(null, "en"))).isEqualTo("[]");
        assertWithMessage("Latin on an English UI").that(show(CitySearch.queries(" Moskva ", "en"))).isEqualTo("[Moskva/en]");
        assertWithMessage("Cyrillic on an English UI: also Russian")
                .that(show(CitySearch.queries("Москва", "en"))).isEqualTo("[Москва/en, Москва/ru]");
        assertWithMessage("Cyrillic on a Russian UI: once").that(show(CitySearch.queries("Москва", "ru"))).isEqualTo("[Москва/ru]");
        assertWithMessage("Ukrainian letters: Ukrainian").that(show(CitySearch.queries("Київ", "en"))).isEqualTo("[Київ/en, Київ/uk]");
        assertWithMessage("Kazakh letters: Kazakh").that(show(CitySearch.queries("Өскемен", "de"))).isEqualTo("[Өскемен/de, Өскемен/kk]");
        assertWithMessage("Belarusian ў").that(show(CitySearch.queries("Магілёў", "en"))).isEqualTo("[Магілёў/en, Магілёў/be]");
        assertWithMessage("Cyrillic on a Ukrainian UI: no Russian added").that(show(CitySearch.queries("Москва", "uk"))).isEqualTo("[Москва/uk]");
        assertWithMessage("empty UI language is English").that(show(CitySearch.queries("Paris", ""))).isEqualTo("[Paris/en]");
    }

    @Test
    void transliteration() {
        assertWithMessage("Moskva").that(CitySearch.toCyrillic("Moskva")).isEqualTo("Москва");
        assertWithMessage("Ekaterinburg").that(CitySearch.toCyrillic("Ekaterinburg")).isEqualTo("Екатеринбург");
        assertWithMessage("Yekaterinburg").that(CitySearch.toCyrillic("Yekaterinburg")).isEqualTo("Екатеринбург");
        assertWithMessage("Rostov-na-Donu").that(CitySearch.toCyrillic("Rostov-na-Donu")).isEqualTo("Ростов-на-дону");
        assertWithMessage("Sankt-Peterburg").that(CitySearch.toCyrillic("Sankt-Peterburg")).isEqualTo("Санкт-петербург");
        assertWithMessage("Velikiy Novgorod").that(CitySearch.toCyrillic("Velikiy Novgorod")).isEqualTo("Великий Новгород");
        assertWithMessage("Voronezh").that(CitySearch.toCyrillic("Voronezh")).isEqualTo("Воронеж");
        assertWithMessage("Kazan'").that(CitySearch.toCyrillic("Kazan'")).isEqualTo("Казань");
        assertWithMessage("Khabarovsk").that(CitySearch.toCyrillic("Khabarovsk")).isEqualTo("Хабаровск");
        assertWithMessage("Irkutsk keeps тск").that(CitySearch.toCyrillic("Irkutsk")).isEqualTo("Иркутск");
        assertWithMessage("Chelyabinsk").that(CitySearch.toCyrillic("Chelyabinsk")).isEqualTo("Челябинск");
        assertWithMessage("Shchelkovo").that(CitySearch.toCyrillic("Shchelkovo")).isEqualTo("Щелково");
        assertWithMessage("Syktyvkar").that(CitySearch.toCyrillic("Syktyvkar")).isEqualTo("Сыктывкар");
        assertWithMessage("Yaroslavl'").that(CitySearch.toCyrillic("Yaroslavl'")).isEqualTo("Ярославль");
        assertWithMessage("Tsaritsyn").that(CitySearch.toCyrillic("Tsaritsyn")).isEqualTo("Царицын");
        assertWithMessage("transliterated pair, English UI")
                .that(pair(CitySearch.transliterated("Ekaterinburg", "en"), "Ekaterinburg")).isEqualTo("Ekaterinburg/ru ->Екатеринбург");
        assertWithMessage("transliterated pair, Ukrainian UI")
                .that(pair(CitySearch.transliterated("Moskva", "uk"), "Moskva")).isEqualTo("Moskva/uk ->Москва");
        assertWithMessage("no transliteration of Cyrillic").that(CitySearch.transliterated("Москва", "en")).isNull();
        assertWithMessage("no transliteration of a half Cyrillic name").that(CitySearch.transliterated("Mosква", "en")).isNull();
        assertWithMessage("y before a vowel is й").that(CitySearch.toCyrillic("Kyiv")).isEqualTo("Кйив");
        assertWithMessage("no transliteration of digits").that(CitySearch.transliterated("12345", "en")).isNull();
        assertWithMessage("no transliteration of one letter").that(CitySearch.transliterated("M", "en")).isNull();
        assertWithMessage("needs more: nothing found").that(CitySearch.needsMore(Collections.emptyList())).isTrue();
        assertWithMessage("needs more: only places without people").that(CitySearch.needsMore(Arrays.asList(0L, 0L))).isTrue();
        assertWithMessage("no more: a city found").that(CitySearch.needsMore(Arrays.asList(0L, 1495066L))).isFalse();
    }

    @Test
    void merge() {
        List<long[]> a = Arrays.asList(new long[]{1, 0}, new long[]{2, 25060});
        List<long[]> b = Arrays.asList(new long[]{3, 10381222}, new long[]{1, 0}, new long[]{4, 25060});
        List<List<long[]>> both = new ArrayList<>();
        both.add(a);
        both.add(b);
        assertWithMessage("merged once, most populous first, equals keep order")
                .that(ids(CitySearch.merge(both, x -> x[0], x -> x[1], 8))).isEqualTo("3 2 4 1");
        assertWithMessage("count cuts").that(ids(CitySearch.merge(both, x -> x[0], x -> x[1], 2))).isEqualTo("3 2");
        assertWithMessage("nothing").that(ids(CitySearch.merge(new ArrayList<List<long[]>>(), x -> x[0], x -> x[1], 8))).isEqualTo("");
    }

    static String ids(List<long[]> l) {
        StringBuilder b = new StringBuilder();
        for (long[] x : l) b.append(b.length() > 0 ? " " : "").append(x[0]);
        return b.toString();
    }

    static String show(List<String[]> l) {
        List<String> s = new ArrayList<>();
        for (String[] x : l) s.add(x[0] + "/" + x[1]);
        return s.toString();
    }

    static String pair(String[] p, String q) {
        return p == null ? null : q + "/" + p[1] + " ->" + p[0];
    }
}
